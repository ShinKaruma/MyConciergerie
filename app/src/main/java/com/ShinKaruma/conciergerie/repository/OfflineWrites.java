package com.ShinKaruma.conciergerie.repository;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.database.OfflineOperationDao;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshot;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public final class OfflineWrites {
    static final String CATALOG = "services";
    public static final String OWNER = "proprietaires";
    static final String APARTMENT = "appartements";
    static final String RENTAL = "locations";
    static final String ASSIGNMENT = "location_services";
    static final String CREATE = "POST";
    static final String EDIT = "PATCH";
    static final String DELETE = "DELETE";

    private final SessionManager session;
    private final long generation;
    private final int user;
    private final AppDatabase db;
    private final OfflineOperationDao operations;
    private final RentalProjection rentals;
    private final Gson gson = new Gson();
    private final Runnable requestSync;
    private final IntConsumer rentalChanged;

    public OfflineWrites(Context context, SessionManager session, long generation) {
        this(session, generation,
                () -> BusinessSync.requestAfterWrite(context.getApplicationContext()),
                id -> RentalReminders.onRentalChanged(context.getApplicationContext(), id));
    }

    // Inject both post-commit effects so repository tests never start real network jobs.
    OfflineWrites(SessionManager session, long generation, Runnable requestSync, IntConsumer rentalChanged) {
        this.requestSync = requestSync;
        this.rentalChanged = rentalChanged;
        this.session = session;
        this.generation = generation;
        synchronized (session) {
            db = session.getDatabase(generation);
            user = session.getCurrentUserId();
        }
        operations = db.offlineOperationDao();
        rentals = new RentalProjection(db, user);
    }

    public LiveData<List<OfflineOperation>> observeUnfinished() {
        return operations.observeUnfinished(user);
    }

    public LiveData<List<OfflineOperation>> observeRecentConfirmations() {
        return operations.observeRecentConfirmations(user);
    }

    public void abandonConflict(int conflict, Consumer<Boolean> completed) {
        db.getTransactionExecutor().execute(() -> {
            OfflineOperation operation;
            synchronized (session) {
                if (!session.isSessionActive(generation)) return;
                operation = operations.forConflict(user, conflict);
            }
            if (operation != null) abandon(operation.sequence, completed);
        });
    }

    public void abandon(long sequence, Consumer<Boolean> completed) {
        store(() -> {
            List<OfflineOperation> operationsToCheck = operations.projections(user);
            OfflineOperation initial = operations.find(user, sequence);
            if (initial == null || !canAbandon(initial)) {
                throw new IllegalStateException("Only a conflict or rejected operation can be abandoned");
            }
            java.util.Set<Long> abandoned = new java.util.HashSet<>();
            abandoned.add(sequence);
            for (OfflineOperation operation : operationsToCheck) {
                if (operation.sequence < sequence) continue;
                if (operation.sequence == sequence || abandoned.contains(operation.predecessor)
                        || abandoned.contains(operation.parentOperation) || sameRental(initial, operation)) {
                    if (!canAbandon(operation) && !(OfflineOperation.PENDING.equals(operation.state)
                            && operation.attempts == 0)) {
                        throw new IllegalStateException("A dependent operation may already have reached the server");
                    }
                    operation.state = OfflineOperation.ABANDONED;
                    operations.update(operation);
                    if (OWNER.equals(operation.entity)) applyOwner(db, operation);
                    abandoned.add(operation.sequence);
                }
            }
        }, completed);
    }

    private static boolean canAbandon(OfflineOperation operation) {
        return OfflineOperation.REJECTED.equals(operation.state) || OfflineOperation.CONFLICT.equals(operation.state);
    }

    private static boolean sameRental(OfflineOperation left, OfflineOperation right) {
        int first = rentalOf(left);
        return first != 0 && first == rentalOf(right);
    }

    private static int rentalOf(OfflineOperation operation) {
        if (RENTAL.equals(operation.entity)) return operation.localId;
        if (ASSIGNMENT.equals(operation.entity)) return operation.parentId;
        return 0;
    }

    public void saveCatalogService(int id, JsonObject request, Consumer<Boolean> completed) {
        store(() -> {
            ScheduleSnapshot cached = db.scheduleSnapshotDao().find("service_catalog");
            var list = cached == null ? new com.google.gson.JsonArray()
                    : com.google.gson.JsonParser.parseString(cached.payload).getAsJsonArray();
            JsonObject before = null;
            int candidateId = id;
            Integer remote = id < 0 ? operations.remoteId(user, CATALOG, id) : null;
            for (var entry : list) {
                JsonObject item = entry.getAsJsonObject();
                if (item.get("id").getAsInt() == id) {
                    before = item;
                    candidateId = id;
                    break;
                } else if (remote != null && item.get("id").getAsInt() == remote) {
                    before = item;
                    candidateId = remote;
                }
            }
            OfflineOperation operation = operation(CATALOG, candidateId, id == 0 ? CREATE : EDIT, request);
            if (id != 0) {
                if (before == null) throw new IllegalStateException("Service is not cached");
                operation.original = before.toString();
                OfflineOperation previous = operations.latest(user, CATALOG, candidateId);
                if (previous != null) {
                    operation.predecessor = previous.sequence;
                    operation.baseRevision = previous.baseRevision;
                } else {
                    operation.baseRevision = requiredRevision(before);
                }
            }
            JsonObject proposed = before == null ? new JsonObject() : before.deepCopy();
            for (var field : request.entrySet()) proposed.add(field.getKey(), field.getValue());
            if (id == 0) proposed.addProperty("actif", true);
            operation.sequence = operations.insert(operation);
            if (id == 0) operation.localId = Math.negateExact(Math.toIntExact(operation.sequence));
            proposed.addProperty("id", operation.localId);
            operation.proposed = proposed.toString();
            operations.update(operation);
            applyCatalog(db, user, operation);
        }, completed);
    }

    static void applyCatalog(AppDatabase database, int user, OfflineOperation operation) {
        var snapshots = database.scheduleSnapshotDao();
        var cached = snapshots.find("service_catalog");
        var list = cached == null ? new com.google.gson.JsonArray()
                : com.google.gson.JsonParser.parseString(cached.payload).getAsJsonArray();
        Integer mapped = operation.localId < 0 ? database.offlineOperationDao().remoteId(user, CATALOG, operation.localId) : null;
        list.asList().removeIf(item -> {
            int id = item.getAsJsonObject().get("id").getAsInt();
            return id == operation.localId || (mapped != null && id == mapped);
        });
        list.add(com.google.gson.JsonParser.parseString(operation.proposed));
        snapshots.save(new ScheduleSnapshot("service_catalog", list.toString()));
    }

    public void saveOwner(com.ShinKaruma.conciergerie.pojo.OwnerDraft draft, Consumer<Integer> completed) {
        var localId = new java.util.concurrent.atomic.AtomicInteger();
        store(() -> {
            requireConcierge();
            OfflineOperation operation = operation(OWNER, 0, CREATE, draft);
            operation.sequence = operations.insert(operation);
            operation.localId = Math.negateExact(Math.toIntExact(operation.sequence));
            localId.set(operation.localId);
            operations.update(operation);
            applyOwner(db, operation);
        }, saved -> completed.accept(saved ? localId.get() : null));
    }

    public void correctOwnerCreation(long sequence, com.ShinKaruma.conciergerie.pojo.OwnerDraft draft,
                                     Consumer<Boolean> completed) {
        store(() -> {
            requireConcierge();
            OfflineOperation old = operations.find(user, sequence);
            if (old == null || !OWNER.equals(old.entity) || !canAbandon(old) || old.remoteId > 0) {
                throw new IllegalStateException("Owner creation cannot be corrected");
            }
            OfflineOperation replacement = operation(OWNER, old.localId, CREATE, draft);
            if (replacement.agencyId != old.agencyId) throw new IllegalStateException("Agency changed");
            replacement.sequence = operations.insert(replacement);
            operations.replaceParent(user, old.sequence, replacement.sequence);
            old.state = OfflineOperation.ABANDONED;
            old.projected = false;
            old.payload = "{}";
            operations.update(old);
            applyOwner(db, replacement);
        }, completed);
    }

    private void requireConcierge() {
        var current = session.getCurrentUser();
        ScheduleSnapshot saved = db.scheduleSnapshotDao().find("account_concierge");
        boolean concierge = current == null ? saved != null && Boolean.parseBoolean(saved.payload)
                : "CONCIERGE".equals(current.getType());
        if (!concierge) throw new IllegalStateException("A concierge is required to create an owner");
    }

    static void applyOwner(AppDatabase db, OfflineOperation operation) {
        var dao = db.scheduleSnapshotDao();
        var saved = dao.find(BusinessSyncRepository.OWNERS);
        var owners = saved == null ? new com.google.gson.JsonArray()
                : com.google.gson.JsonParser.parseString(saved.payload).getAsJsonArray();
        owners.asList().removeIf(item -> item.getAsJsonObject().get("id").getAsInt() == operation.localId);
        if (!OfflineOperation.ABANDONED.equals(operation.state)) {
            Gson gson = new Gson();
            var owner = gson.fromJson(operation.payload, com.ShinKaruma.conciergerie.pojo.OwnerDraft.class);
            owners.add(gson.toJsonTree(owner.toOwner(operation.localId)));
        }
        dao.save(new ScheduleSnapshot(BusinessSyncRepository.OWNERS, owners.toString()));
    }

    public void saveApartment(int id, Object request, com.ShinKaruma.conciergerie.pojo.Proprietaire owner,
                              Consumer<Boolean> completed) {
        store(() -> {
            int target = id == 0 ? 0 : remoteId(APARTMENT, id);
            if (id < 0 && db.appartementDao().findByServerId(user, id) != null) target = id;
            OfflineOperation operation = operation(APARTMENT, target, id == 0 ? CREATE : EDIT, request);
            if (id != 0) setApartmentVersion(operation);
            if (owner.getProprietaireId() < 0) {
                OfflineOperation parent = operations.latest(user, OWNER, owner.getProprietaireId());
                Integer remoteOwner = operations.remoteId(user, OWNER, owner.getProprietaireId());
                if (parent == null && remoteOwner == null) throw new IllegalStateException("Unknown local owner");
                if (parent != null) operation.parentOperation = parent.sequence;
                if (parent == null) {
                    JsonObject payload = com.google.gson.JsonParser.parseString(operation.payload).getAsJsonObject();
                    payload.addProperty("proprietaire", "/api/proprietaires/" + remoteOwner);
                    operation.payload = payload.toString();
                }
            }
            JsonObject proposal = gson.toJsonTree(request).getAsJsonObject();
            proposal.add("proprietaire", gson.toJsonTree(owner));
            operation.sequence = operations.insert(operation);
            if (target == 0) operation.localId = Math.negateExact(Math.toIntExact(operation.sequence));
            proposal.addProperty("id", operation.localId);
            proposal.addProperty("revision", operation.baseRevision);
            operation.proposed = gson.toJson(proposal);
            operations.update(operation);
            applyApartment(db, user, operation);
        }, completed);
    }

    public void deleteApartment(int id, Consumer<Boolean> completed) {
        store(() -> {
            var row = db.appartementDao().findByServerId(user, id);
            if (row == null || !db.locationDao().findForAppartement(row.id).isEmpty()) {
                throw new IllegalStateException("Apartment unavailable or has bookings");
            }
            OfflineOperation operation = operation(APARTMENT, id, DELETE, new JsonObject());
            if (id < 0 && cancelUnsentCreation(APARTMENT, id)) {
                applyApartment(db, user, operation);
                return;
            }
            setApartmentVersion(operation);
            operation.sequence = operations.insert(operation);
            applyApartment(db, user, operation);
        }, completed);
    }

    private void setApartmentVersion(OfflineOperation operation) {
        var before = db.scheduleSnapshotDao().find("apartment/" + operation.localId);
        if (before == null) throw new IllegalStateException("Apartment detail has not been synchronized");
        operation.original = before.payload;
        OfflineOperation previous = operations.latest(user, APARTMENT, operation.localId);
        if (previous != null) {
            operation.predecessor = previous.sequence;
            operation.baseRevision = previous.baseRevision;
        } else {
            operation.baseRevision = requiredRevision(com.google.gson.JsonParser.parseString(before.payload).getAsJsonObject());
        }
    }

    static void applyApartment(AppDatabase db, int user, OfflineOperation operation) {
        int id = operation.localId;
        String snapshot = "apartment/" + id;
        var dao = db.appartementDao();
        var row = dao.findByServerId(user, id);
        if (operation.proposed == null) {
            db.scheduleSnapshotDao().deleteMatching(snapshot);
            if (row != null) {
                dao.deleteLocations(row.id);
                dao.delete(row);
            }
            return;
        }
        var apartment = new Gson().fromJson(operation.proposed, com.ShinKaruma.conciergerie.pojo.Appartement.class);
        if (row == null) {
            row = new com.ShinKaruma.conciergerie.database.AppartementEntity();
            row.serverId = id;
            row.userId = user;
            row.detailsSynced = true;
        }
        row.name = apartment.getNom();
        row.address = apartment.getAdresse();
        row.ownerName = apartment.getProprietaire().toString();
        row.ownerColor = apartment.getProprietaire().getCouleur();
        row.kitsAvailable = apartment.getNbKitsDispo();
        dao.upsertAll(List.of(row));
        db.scheduleSnapshotDao().save(new ScheduleSnapshot(snapshot, operation.proposed));
    }

    public void createRental(int apartment, Object request, Consumer<Boolean> completed) {
        store(() -> {
            OfflineOperation operation = operation(RENTAL, 0, CREATE, request);
            operation.parentId = apartment;
            OfflineOperation parent = operations.latest(user, "appartements", apartment);
            if (parent != null) operation.parentOperation = parent.sequence;
            JsonObject proposed = gson.toJsonTree(request).getAsJsonObject();
            rentals.prepareCreation(apartment, proposed);
            operation.sequence = operations.insert(operation);
            operation.localId = Math.negateExact(Math.toIntExact(operation.sequence));
            proposed.addProperty("id", operation.localId);
            operation.proposed = gson.toJson(proposed);
            operations.update(operation);
            rentals.apply(operation);
        }, rentalSaved(0, completed));
    }

    public void assignService(int rental, com.ShinKaruma.conciergerie.pojo.CatalogService catalog,
                              int quantity, Consumer<Boolean> completed) {
        store(() -> {
            int target = rentals.hasSnapshot(rental) ? rental : remoteId(RENTAL, rental);
            JsonObject before = rentals.read(target);
            int serviceId = catalog.getId();
            OfflineOperation service = operations.latest(user, CATALOG, serviceId);
            if (serviceId < 0 && service == null) serviceId = remoteId(CATALOG, serviceId);
            OfflineOperation operation = operation(ASSIGNMENT, 0, CREATE,
                    new com.ShinKaruma.conciergerie.adders.LocationServiceRequest(target, serviceId, quantity));
            operation.parentId = target;
            if (service != null) operation.predecessor = service.sequence;
            OfflineOperation previous = operations.latest(user, RENTAL, target);
            if (previous != null) operation.parentOperation = previous.sequence;
            operation.original = gson.toJson(before);
            operation.sequence = operations.insert(operation);
            operation.localId = Math.negateExact(Math.toIntExact(operation.sequence));
            JsonObject assignment = new JsonObject();
            assignment.addProperty("id", operation.localId);
            assignment.addProperty("quantite", quantity);
            assignment.addProperty("nomServiceApplique", catalog.toString());
            assignment.addProperty("statut", "PREVUE");
            assignment.addProperty("typeTarificationApplique", catalog.getTypeTarification());
            before.getAsJsonArray("services").add(assignment);
            operation.proposed = gson.toJson(before);
            operations.update(operation);
            rentals.apply(operation);
        }, rentalSaved(0, completed));
    }

    public void changeService(int rental, int assignment, boolean realize, Object request, Consumer<Boolean> completed) {
        store(() -> {
            int target = rentals.hasSnapshot(rental) ? rental : remoteId(RENTAL, rental);
            JsonObject before = rentals.read(target);
            JsonObject line = null;
            int id = assignment;
            for (var candidate : before.getAsJsonArray("services")) {
                JsonObject entry = candidate.getAsJsonObject();
                if (entry.get("id").getAsInt() == id) line = entry;
            }
            if (line == null || !"PREVUE".equals(line.get("statut").getAsString())) {
                throw new IllegalStateException("Scheduled service unavailable");
            }
            OfflineOperation operation = operation(ASSIGNMENT, id, realize ? "realiser" : "annuler", request);
            operation.parentId = target;
            operation.original = gson.toJson(before);
            OfflineOperation previous = operations.latest(user, ASSIGNMENT, id);
            if (previous == null) {
                operation.baseRevision = requiredRevision(line);
            } else {
                operation.predecessor = previous.sequence;
                operation.baseRevision = previous.baseRevision;
            }
            line.addProperty("statut", realize ? "REALISEE" : "ANNULEE");
            operation.proposed = gson.toJson(before);
            operation.sequence = operations.insert(operation);
            rentals.apply(operation);
        }, rentalSaved(0, completed));
    }

    public void resolveFields(int conflict, String entity, JsonObject server, JsonObject fields,
                              Consumer<Boolean> completed) {
        store(() -> {
            if (!List.of(APARTMENT, CATALOG).contains(entity)) throw new IllegalArgumentException("Invalid conflict target");
            int id = server.get("id").getAsInt();
            OfflineOperation previous = operations.latest(user, entity, id);
            ensureConflictCanBeResolved(previous, conflict);
            JsonObject proposal = server.deepCopy();
            for (var field : fields.entrySet()) proposal.add(field.getKey(), field.getValue());
            OfflineOperation resolution = operation(entity, id, EDIT, fields);
            resolution.baseRevision = requiredRevision(server);
            resolution.original = server.toString();
            resolution.proposed = proposal.toString();
            resolution.resolutionId = conflict;
            resolution.sequence = operations.insert(resolution);
            if (APARTMENT.equals(entity)) applyApartment(db, user, resolution);
            else applyCatalog(db, user, resolution);
        }, completed);
    }

    private void ensureConflictCanBeResolved(OfflineOperation previous, int conflict) {
        while (previous != null) {
            if (java.util.Objects.equals(previous.conflictId, conflict)) return;
            if (java.util.Objects.equals(previous.resolutionId, conflict)
                    && List.of(OfflineOperation.CONFLICT, OfflineOperation.REJECTED).contains(previous.state)) {
                previous.state = OfflineOperation.ABANDONED;
                operations.update(previous);
                return;
            }
            if (!OfflineOperation.PENDING.equals(previous.state) || previous.attempts != 0 || previous.predecessor == null) {
                throw new IllegalStateException("Another change is already pending");
            }
            previous = operations.find(user, previous.predecessor);
        }
    }

    public void resolveRentalDates(int conflict, com.ShinKaruma.conciergerie.pojo.LocationDetail server,
                                   Object request, Consumer<Boolean> completed) {
        store(() -> {
            int target = server.getId();
            OfflineOperation previous = operations.latest(user, RENTAL, target);
            ensureConflictCanBeResolved(previous, conflict);
            JsonObject before = gson.toJsonTree(server).getAsJsonObject();
            JsonObject after = before.deepCopy();
            JsonObject changes = gson.toJsonTree(request).getAsJsonObject();
            after.add("dateDebut", changes.get("dateDebut"));
            after.add("dateFin", changes.get("dateFin"));
            OfflineOperation resolution = operation(RENTAL, target, EDIT, request);
            resolution.baseRevision = requiredRevision(before);
            resolution.resolutionId = conflict;
            resolution.parentId = server.getAppartementId();
            resolution.original = before.toString();
            resolution.proposed = after.toString();
            resolution.sequence = operations.insert(resolution);
            rentals.apply(resolution);
        }, rentalSaved(server.getId(), completed));
    }

    public void correctOverlappingCreation(long sequence, Object dates, Consumer<Boolean> completed) {
        store(() -> {
            OfflineOperation old = operations.find(user, sequence);
            if (old == null || !RENTAL.equals(old.entity) || !CREATE.equals(old.action)
                    || !OfflineOperation.CONFLICT.equals(old.state) || !"rental_overlap".equals(old.failure)) {
                throw new IllegalStateException("The creation is no longer available for correction");
            }
            JsonObject request = com.google.gson.JsonParser.parseString(old.payload).getAsJsonObject();
            JsonObject proposal = com.google.gson.JsonParser.parseString(old.proposed).getAsJsonObject();
            JsonObject changes = gson.toJsonTree(dates).getAsJsonObject();
            for (String field : List.of("dateDebut", "dateFin")) {
                request.add(field, changes.get(field));
                proposal.add(field, changes.get(field));
            }
            OfflineOperation updated = operation(RENTAL, old.localId, CREATE, request);
            if (old.agencyId != updated.agencyId) throw new IllegalStateException("Agency changed");
            updated.parentId = old.parentId;
            updated.parentOperation = old.parentOperation;
            updated.proposed = proposal.toString();
            // A corrected submission has a new request key but keeps its causal slot.
            updated.sequence = old.sequence;
            operations.update(updated);
            old.sequence = 0;
            old.state = OfflineOperation.ABANDONED;
            old.projected = false;
            old.payload = "{}";
            old.proposed = null;
            operations.insert(old);

            for (OfflineOperation dependent : operations.projections(user)) {
                if (dependent.sequence <= updated.sequence) continue;
                if (RENTAL.equals(dependent.entity) && dependent.localId == updated.localId) break;
                if (!ASSIGNMENT.equals(dependent.entity) || dependent.parentId != updated.localId
                        || dependent.proposed == null) continue;
                JsonObject snapshot = com.google.gson.JsonParser.parseString(dependent.proposed).getAsJsonObject();
                for (String field : List.of("dateDebut", "dateFin")) snapshot.add(field, changes.get(field));
                dependent.proposed = snapshot.toString();
                operations.update(dependent);
            }
            OfflineOperation tail = operations.latest(user, RENTAL, old.localId);
            if (tail == null || DELETE.equals(tail.action) || !rentals.hasSnapshot(old.localId)) return;
            if (tail.sequence == updated.sequence) {
                JsonObject visible = rentals.read(old.localId);
                for (String field : List.of("dateDebut", "dateFin")) visible.add(field, changes.get(field));
                updated.proposed = visible.toString();
                operations.update(updated);
                rentals.apply(updated);
            }
        }, rentalSaved(0, completed));
    }

    public void editRental(int id, Object request, Consumer<Boolean> completed) {
        changeRental(id, EDIT, request, completed);
    }

    public void deleteRental(int id, Consumer<Boolean> completed) {
        changeRental(id, DELETE, new JsonObject(), completed);
    }

    private void changeRental(int id, String action, Object request, Consumer<Boolean> completed) {
        store(() -> {
            int target = rentals.hasSnapshot(id) ? id : remoteId(RENTAL, id);
            JsonObject before = rentals.read(target);
            OfflineOperation previous = operations.latest(user, RENTAL, target);
            OfflineOperation operation = operation(RENTAL, target, action, request);
            operation.original = gson.toJson(before);
            operation.parentId = before.getAsJsonObject("appartement").get("id").getAsInt();
            if (DELETE.equals(action) && target < 0 && cancelUnsentCreation(RENTAL, target)) {
                rentals.apply(operation);
                return;
            }
            if (previous != null) {
                operation.predecessor = previous.sequence;
                operation.baseRevision = previous.baseRevision;
            } else {
                operation.baseRevision = requiredRevision(before);
            }
            if (EDIT.equals(action)) {
                JsonObject changes = gson.toJsonTree(request).getAsJsonObject();
                JsonObject after = before.deepCopy();
                after.add("dateDebut", changes.get("dateDebut"));
                after.add("dateFin", changes.get("dateFin"));
                operation.proposed = gson.toJson(after);
            }
            operation.sequence = operations.insert(operation);
            rentals.apply(operation);
        }, rentalSaved(id, completed));
    }

    private boolean cancelUnsentCreation(String entity, int id) {
        List<OfflineOperation> chain = new java.util.ArrayList<>();
        java.util.Set<Long> dependencies = new java.util.HashSet<>();
        for (OfflineOperation operation : operations.projections(user)) {
            boolean sameEntity = entity.equals(operation.entity) && id == operation.localId;
            boolean dependent = dependencies.contains(operation.predecessor) || dependencies.contains(operation.parentOperation);
            if (sameEntity || dependent) {
                chain.add(operation);
                dependencies.add(operation.sequence);
            }
        }
        if (chain.isEmpty() || !CREATE.equals(chain.get(0).action)
                || chain.stream().anyMatch(op -> op.attempts != 0 || !OfflineOperation.PENDING.equals(op.state))) {
            return false;
        }
        for (OfflineOperation operation : chain) {
            operation.state = OfflineOperation.ABANDONED;
            operation.projected = false;
            operation.payload = "{}";
            operation.original = null;
            operation.proposed = null;
            operations.update(operation);
        }
        return true;
    }

    private Consumer<Boolean> rentalSaved(int id, Consumer<Boolean> callback) {
        return saved -> {
            if (saved && session.isSessionActive(generation)) {
                rentalChanged.accept(id);
            }
            callback.accept(saved);
        };
    }

    static int requiredRevision(JsonObject data) {
        if (!data.has("revision") || data.get("revision").getAsInt() < 1) {
            throw new IllegalStateException("Refresh required before editing a legacy cache row");
        }
        return data.get("revision").getAsInt();
    }

    int remoteId(String entity, int id) {
        if (id > 0) return id;
        Integer remote = operations.remoteId(user, entity, id);
        return remote == null ? id : remote;
    }

    OfflineOperation operation(String entity, int id, String action, Object request) {
        OfflineOperation operation = new OfflineOperation();
        operation.operationId = UUID.randomUUID().toString();
        operation.userId = user;
        ScheduleSnapshot scope = db.scheduleSnapshotDao().find("offline_agency");
        if (scope == null) throw new IllegalStateException("Verify the account before the first offline write");
        operation.agencyId = Integer.parseInt(scope.payload);
        var account = session.getCurrentUser();
        if (operation.agencyId <= 0 || (account != null && account.getConciergerie() != null
                && account.getConciergerie().getId() != operation.agencyId)) {
            throw new IllegalStateException("Account agency changed");
        }
        operation.entity = entity;
        operation.localId = id;
        operation.action = action;
        operation.payload = request instanceof JsonObject json ? json.toString() : gson.toJson(request);
        operation.createdAt = System.currentTimeMillis();
        return operation;
    }

    void store(Runnable transaction, Consumer<Boolean> result) {
        db.getTransactionExecutor().execute(() -> {
            boolean saved = false;
            synchronized (session) {
                if (session.isSessionActive(generation) && !session.requiresOnlineVerification()) {
                    try {
                        db.runInTransaction(transaction);
                        session.recordWrite(generation);
                        saved = true;
                    } catch (RuntimeException error) {
                        // This callback reports failure without logging mutation payloads.
                    }
                }
            }
            boolean committed = saved;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (committed && session.isSessionActive(generation)) {
                    requestSync.run();
                }
                result.accept(committed);
            });
        });
    }

    public static boolean preservesLocalView(AppDatabase db, int user) {
        return db.offlineOperationDao().hasProjections(user);
    }
}
