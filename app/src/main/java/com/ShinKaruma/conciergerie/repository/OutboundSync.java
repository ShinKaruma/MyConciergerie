package com.ShinKaruma.conciergerie.repository;

import static com.ShinKaruma.conciergerie.database.OfflineOperation.*;

import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.database.OfflineOperationDao;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.RateLimitedException;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;

public final class OutboundSync {
    private static final MediaType JSON = MediaType.get("application/json");
    private static final MediaType MERGE_PATCH = MediaType.get("application/merge-patch+json");

    public interface Transport {
        <T> Response<T> exchange(Call<T> call) throws IOException;
    }

    private final SessionManager session;
    private final long generation;
    private final int user;
    private final int agency;
    private final OfflineOperationDao dao;
    private final com.ShinKaruma.conciergerie.database.AppDatabase database;
    private final APIInterface api;

    public OutboundSync(SessionManager session, long generation, APIInterface api, int agency) {
        this.session = session;
        this.generation = generation;
        this.api = api;
        this.agency = agency;
        synchronized (session) {
            database = session.getDatabase(generation);
            dao = database.offlineOperationDao();
            user = session.getCurrentUserId();
        }
    }

    public void drain(Transport transport) throws IOException {
        List<OfflineOperation> ready;
        synchronized (session) {
            checkSession();
            if (agency <= 0) return;
            ready = dao.ready(user, agency, System.currentTimeMillis());
        }
        for (OfflineOperation candidate : ready) {
            Call<JsonObject> call;
            OfflineOperation operation;
            synchronized (session) {
                checkSession();
                operation = dao.find(user, candidate.sequence);
                if (operation == null || operation.agencyId != agency || operation.retryAt > System.currentTimeMillis()
                        || !List.of(PENDING, RETRY, SENDING).contains(operation.state)) continue;
                OfflineOperation previous = dependency(operation.predecessor);
                OfflineOperation parent = dependency(operation.parentOperation);
                if (!confirmed(previous) || !confirmed(parent)) continue;
                call = createCall(operation, previous, parent);
                operation.state = SENDING;
                operation.attempts++;
                operation.retryAt = 0;
                dao.update(operation);
            }
            Response<JsonObject> result;
            try {
                result = transport.exchange(call);
                if (result.code() == 429) {
                    if (result.errorBody() != null) result.errorBody().close();
                    throw RateLimitedException.from(result.headers().get("Retry-After"), operation.attempts);
                }
            } catch (RateLimitedException limit) {
                synchronized (session) {
                    checkSession();
                    operation.state = RETRY;
                    operation.failure = "http_429";
                    operation.retryAt = limit.retryAtMillis();
                    dao.update(operation);
                }
                // A shared account or gateway quota applies to subsequent operations too.
                throw limit;
            } catch (IOException | RuntimeException error) {
                synchronized (session) {
                    checkSession();
                    retry(operation, "transport");
                    dao.update(operation);
                }
                continue;
            }

            try (ResponseBody errorBody = result.errorBody()) {
                synchronized (session) {
                    checkSession();
                    apply(operation, result);
                    database.runInTransaction(() -> {
                        dao.update(operation);
                        if (CONFIRMED.equals(operation.state) && operation.resolutionId != null) {
                            OfflineOperation old = dao.forConflict(user, operation.resolutionId);
                            if (old != null) {
                                old.state = ABANDONED;
                                dao.update(old);
                                dao.replacePredecessor(user, old.sequence, operation.sequence);
                                dao.replaceParent(user, old.sequence, operation.sequence);
                            }
                        }
                    });
                    if (result.code() == 401) throw new IOException("Session requires verification");
                }
            }
        }
    }

    private void checkSession() throws IOException {
        if (!session.isSessionActive(generation) || session.requiresOnlineVerification()) {
            throw new IOException("Offline writes belong to an inactive session");
        }
    }

    private OfflineOperation dependency(Long sequence) throws IOException {
        if (sequence == null) return null;
        OfflineOperation operation = dao.find(user, sequence);
        if (operation == null || operation.agencyId != agency) throw new IOException("Missing operation dependency");
        return operation;
    }

    private static boolean confirmed(OfflineOperation operation) {
        return operation == null || CONFIRMED.equals(operation.state);
    }

    private Call<JsonObject> createCall(OfflineOperation operation, OfflineOperation previous, OfflineOperation parent) {
        int id = previous != null ? previous.remoteId : operation.localId;
        int revision = previous != null ? previous.remoteRevision : operation.baseRevision;
        String path = operation.entity;
        String apartmentPayload = operation.payload;
        if (parent != null && OfflineWrites.APARTMENT.equals(operation.entity)) {
            JsonObject rewritten = JsonParser.parseString(apartmentPayload).getAsJsonObject();
            rewritten.addProperty("proprietaire", "/api/proprietaires/" + parent.remoteId);
            apartmentPayload = rewritten.toString();
        }

        return switch (operation.action) {
            case "POST" -> {
                String payload = apartmentPayload;
                boolean assignment = OfflineWrites.ASSIGNMENT.equals(operation.entity);
                if ((parent != null && !OfflineWrites.APARTMENT.equals(operation.entity))
                        || (assignment && previous != null)) {
                    JsonObject rewritten = JsonParser.parseString(payload).getAsJsonObject();
                    if (parent != null) {
                        rewritten.addProperty(OfflineWrites.RENTAL.equals(operation.entity) ? "appartementId" : "locationId",
                                parent.remoteId);
                    }
                    if (assignment && previous != null) rewritten.addProperty("serviceId", previous.remoteId);
                    payload = rewritten.toString();
                }
                yield api.postOffline(path, operation.operationId, null, RequestBody.create(payload, JSON));
            }
            case "PATCH" -> api.patchOffline(path + "/" + id, operation.operationId, revision, operation.resolutionId,
                    RequestBody.create(apartmentPayload, MERGE_PATCH));
            case "DELETE" -> api.deleteOffline(path + "/" + id, operation.operationId, revision);
            case "realiser", "annuler" -> api.postOffline(path + "/" + id + "/" + operation.action,
                    operation.operationId, revision, RequestBody.create(operation.payload, JSON));
            default -> throw new IllegalStateException("Unknown offline operation");
        };
    }

    private static void apply(OfflineOperation operation, Response<JsonObject> result) {
        int status = result.code();
        if (result.isSuccessful()) {
            JsonObject receipt = result.body();
            boolean deleted = "DELETE".equals(operation.action) && status == 204;
            if (result.headers().get("Idempotency-Replayed") == null
                    || (!deleted && (receipt == null || !receipt.has("id") || !receipt.has("revision")
                    || receipt.get("id").getAsInt() <= 0 || receipt.get("revision").getAsInt() <= 0))) {
                retry(operation, "missing_receipt");
                return;
            }
            operation.state = CONFIRMED;
            operation.failure = null;
            if (!deleted) {
                operation.remoteId = receipt.get("id").getAsInt();
                operation.remoteRevision = receipt.get("revision").getAsInt();
            }
            return;
        }
        if (status == 401 || status == 408 || status == 425 || status >= 500) {
            retry(operation, "http_" + status);
        } else {
            operation.state = status == 409 || status == 412 ? CONFLICT : REJECTED;
            operation.failure = status == 404 ? "target_unavailable" : "http_" + status;
            if (status == 409 && result.errorBody() != null) {
                try {
                    var error = JsonParser.parseString(result.errorBody().string()).getAsJsonObject();
                    String code = error.has("code") ? error.get("code").getAsString() : "";
                    if (List.of("stale_revision", "rental_overlap", "idempotency_key_reused",
                            "owner_email_unavailable").contains(code)) {
                        operation.failure = code;
                        if (error.has("conflictId")) operation.conflictId = error.get("conflictId").getAsInt();
                        if ("idempotency_key_reused".equals(code)) operation.state = REJECTED;
                    }
                } catch (IOException | RuntimeException ignored) {
                    // A generic HTTP status is enough to preserve a failed operation.
                }
            }
        }
    }

    private static void retry(OfflineOperation operation, String reason) {
        operation.state = RETRY;
        long delay = Math.min(TimeUnit.HOURS.toMillis(1),
                TimeUnit.SECONDS.toMillis(30) << Math.min(7, operation.attempts - 1));
        operation.retryAt = System.currentTimeMillis() + delay;
        operation.failure = reason;
    }
}
