package com.ShinKaruma.conciergerie.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshot;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshotDao;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Appartement;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.pojo.Location;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.pojo.PlanningDay;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.ShinKaruma.conciergerie.pojo.Proprietaire;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import retrofit2.Call;
import retrofit2.Response;

public final class BusinessSyncRepository {
    private static final String CATALOG = "service_catalog";
    static final String OWNERS = "property_owners";
    private static final String LAST_SYNC = "last_business_sync";
    private static final String LOCATION_PREFIX = "location/";
    private static final Type CATALOG_TYPE = new TypeToken<List<CatalogService>>() {}.getType();
    private static final Type OWNERS_TYPE = new TypeToken<List<Proprietaire>>() {}.getType();

    public interface Reader {
        <T> T read(Call<T> call) throws IOException;
    }

    private final SessionManager session;
    private final long generation;
    private final AppDatabase database;
    private final ScheduleSnapshotDao snapshots;
    private final APIInterface api;
    private final Gson gson = new Gson();

    public BusinessSyncRepository(SessionManager session, long generation, APIInterface api) {
        this.session = session;
        this.generation = generation;
        this.database = session.getDatabase(generation);
        this.snapshots = database.scheduleSnapshotDao();
        this.api = api;
    }

    public void refresh(Reader reader) throws IOException {
        synchronized (session) {
            if (!session.isSessionActive(generation)
                    || database.offlineOperationDao().hasUncertainCreations(session.getCurrentUserId())) return;
        }
        long revision = session.getWriteRevision();
        List<Appartement> apartments = readPages(api::getAppartementsPage, Appartement::getId, reader);
        AppartementRepository apartmentRepository = new AppartementRepository(session, generation, api);
        ScheduleRepository scheduleRepository = new ScheduleRepository(session, generation, api);
        List<Appartement> details = new ArrayList<>();
        Set<Integer> locationIds = new LinkedHashSet<>();
        for (Appartement apartment : apartments) {
            int id = apartment.getId();
            Appartement detail = reader.read(api.getAppartementById(id));
            if (detail.getId() != id || detail.getLocations() == null) {
                throw new IOException("Incomplete apartment detail");
            }
            details.add(detail);
            for (Location location : detail.getLocations()) {
                if (location == null || location.getId() <= 0) throw new IOException("Invalid location");
                locationIds.add(location.getId());
            }
            Location active = detail.getLocationActive();
            if (active != null && active.getId() > 0) locationIds.add(active.getId());
        }

        List<PlanningDay> planning = reader.read(api.getPlanning());
        List<PlanningDaySummary> summaries = ScheduleRepository.summarizePlanning(planning);
        for (PlanningDaySummary day : summaries) {
            for (PlanningDaySummary.Event event : day.events) {
                if (event.locationId > 0) locationIds.add(event.locationId);
            }
        }
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Paris"));
        List<CalendarEvent> calendar = ScheduleRepository.validateCalendar(reader.read(scheduleRepository.calendarCall(today)));
        for (CalendarEvent event : calendar) {
            if (event.id > 0) locationIds.add(event.id);
        }
        List<Proprietaire> owners = readPages(api::getProprietairesPage, Proprietaire::getProprietaireId, reader);
        List<CatalogService> catalog = readPages(api::getServices, CatalogService::getId, reader);

        Map<Integer, LocationDetail> locations = new LinkedHashMap<>();
        for (int id : locationIds) {
            LocationDetail location = reader.read(api.getLocation(id));
            if (!validLocation(location, id)) {
                throw new IOException("Incomplete rental detail");
            }
            locations.put(id, location);
        }

        // Build every response before opening a Room transaction. A failed page never replaces the cache.
        synchronized (session) {
            if (!session.isSessionActive(generation) || revision != session.getWriteRevision()) {
                throw new IOException("Session or data changed during synchronization");
            }
            database.runInTransaction(() -> {
                apartmentRepository.saveCompleteSync(apartments, details);
                scheduleRepository.saveForSync(summaries, calendar);
                snapshots.deleteMatching(LOCATION_PREFIX + "%");
                for (Map.Entry<Integer, LocationDetail> location : locations.entrySet()) {
                    save(LOCATION_PREFIX + location.getKey(), location.getValue());
                }
                save(OWNERS, owners);
                save(CATALOG, catalog);
                restoreProjections();
                save(LAST_SYNC, System.currentTimeMillis());
            });
        }
    }

    private void restoreProjections() {
        int user = session.getCurrentUserId();
        var outbox = database.offlineOperationDao();
        List<OfflineOperation> operations = outbox.projections(user);
        Map<Integer, List<OfflineOperation>> apartmentGroups = new LinkedHashMap<>();
        Map<Integer, List<OfflineOperation>> catalogGroups = new LinkedHashMap<>();
        Map<Integer, List<OfflineOperation>> groups = new LinkedHashMap<>();
        for (OfflineOperation operation : operations) {
            if (OfflineWrites.OWNER.equals(operation.entity)) {
                if (OfflineOperation.CONFIRMED.equals(operation.state)
                        || OfflineOperation.ABANDONED.equals(operation.state)) {
                    clearProjections(outbox, List.of(operation));
                } else {
                    OfflineWrites.applyOwner(database, operation);
                }
            }
            if (OfflineWrites.CATALOG.equals(operation.entity)) {
                catalogGroups.computeIfAbsent(operation.localId, key -> new ArrayList<>()).add(operation);
            }
            if (OfflineWrites.APARTMENT.equals(operation.entity)) {
                apartmentGroups.computeIfAbsent(operation.localId, key -> new ArrayList<>()).add(operation);
            }
            if (OfflineWrites.RENTAL.equals(operation.entity) || OfflineWrites.ASSIGNMENT.equals(operation.entity)) {
                int rentalId = OfflineWrites.RENTAL.equals(operation.entity) ? operation.localId : operation.parentId;
                groups.computeIfAbsent(rentalId, key -> new ArrayList<>()).add(operation);
            }
        }
        for (List<OfflineOperation> group : catalogGroups.values()) {
            if (resolved(group)) {
                clearProjections(outbox, group);
                continue;
            }
            for (OfflineOperation operation : group) {
                if (!OfflineOperation.ABANDONED.equals(operation.state)) OfflineWrites.applyCatalog(database, user, operation);
            }
        }
        for (var entry : apartmentGroups.entrySet()) {
            List<OfflineOperation> group = entry.getValue();
            OfflineOperation last = group.stream().filter(operation -> !OfflineOperation.ABANDONED.equals(operation.state))
                    .reduce((earlier, later) -> later).orElse(group.get(group.size() - 1));
            if (resolved(group)) {
                clearProjections(outbox, group);
                continue;
            }
            if (last.localId < 0) {
                Integer mapped = outbox.remoteId(user, OfflineWrites.APARTMENT, last.localId);
                if (mapped != null) {
                    var duplicate = database.appartementDao().findByServerId(user, mapped);
                    if (duplicate != null) {
                        database.appartementDao().deleteLocations(duplicate.id);
                        database.appartementDao().delete(duplicate);
                    }
                }
            }
            OfflineWrites.applyApartment(database, user, last);
        }
        RentalProjection rentals = new RentalProjection(database, user);
        for (var entry : groups.entrySet()) {
            int rentalId = entry.getKey();
            List<OfflineOperation> group = entry.getValue();
            OfflineOperation last = group.stream().filter(operation -> !OfflineOperation.ABANDONED.equals(operation.state))
                    .reduce((earlier, later) -> later).orElse(group.get(group.size() - 1));
            if (resolved(group)) {
                clearProjections(outbox, group);
                continue;
            }
            if (rentalId < 0) {
                Integer mapped = outbox.remoteId(user, OfflineWrites.RENTAL, rentalId);
                if (mapped != null) rentals.remove(mapped);
            }
            rentals.apply(last);
        }
    }

    private static boolean resolved(List<OfflineOperation> group) {
        return group.stream().allMatch(operation -> OfflineOperation.CONFIRMED.equals(operation.state)
                || OfflineOperation.ABANDONED.equals(operation.state));
    }

    private static void clearProjections(com.ShinKaruma.conciergerie.database.OfflineOperationDao outbox,
                                         List<OfflineOperation> group) {
        for (OfflineOperation operation : group) {
            operation.projected = false;
            operation.payload = "{}";
            operation.original = null;
            operation.proposed = null;
            outbox.update(operation);
        }
    }

    static <T> List<T> readPages(IntFunction<Call<List<T>>> request, ToIntFunction<T> id, Reader reader)
            throws IOException {
        Set<Integer> seen = new HashSet<>();
        List<T> results = new ArrayList<>();
        for (int page = 1; ; page++) {
            List<T> rows = reader.read(request.apply(page));
            if (rows.isEmpty()) return results;
            for (T row : rows) {
                if (row == null || id.applyAsInt(row) <= 0 || !seen.add(id.applyAsInt(row))) {
                    throw new IOException("Incomplete or repeated collection page");
                }
                results.add(row);
            }
        }
    }

    public static <T> T requireSuccess(Call<T> call) throws IOException {
        Response<T> response = call.execute();
        if (response.errorBody() != null) response.errorBody().close();
        if (!response.isSuccessful() || response.body() == null) {
            throw new IOException("Synchronization request failed: HTTP " + response.code());
        }
        return response.body();
    }

    public LiveData<Long> observeLastSync() {
        return observe(LAST_SYNC, Long.class);
    }

    public void refreshConflicts(Reader reader) throws IOException {
        List<JsonObject> rows = new ArrayList<>();
        int cursor = 0;
        while (true) {
            JsonObject response = reader.read(api.getOfflineConflicts(cursor));
            for (var item : response.getAsJsonArray("items")) rows.add(item.getAsJsonObject());
            if (!response.has("next") || response.get("next").isJsonNull()) break;
            int next = response.get("next").getAsInt();
            if (next <= cursor) throw new IOException("Invalid conflict page");
            cursor = next;
        }
        synchronized (session) {
            if (!session.isSessionActive(generation)) return;
            database.runInTransaction(() -> {
                List<JsonObject> open = new ArrayList<>();
                var queue = database.offlineOperationDao();
                int user = session.getCurrentUserId();
                for (JsonObject row : rows) {
                    if (!row.get("resolved").getAsBoolean()) {
                        open.add(row);
                        continue;
                    }
                    var revision = row.get("resolvedRevision");
                    OfflineOperation local = queue.forConflict(user, row.get("id").getAsInt());
                    if (local != null && revision != null && !revision.isJsonNull()) {
                        local.state = OfflineOperation.CONFIRMED;
                        local.remoteId = row.get("entityId").getAsInt();
                        local.remoteRevision = revision.getAsInt();
                        local.failure = null;
                        queue.update(local);
                    } else if (local != null && row.has("outcome")) {
                        String outcome = row.get("outcome").getAsString();
                        if (List.of("target_unavailable", "server_kept").contains(outcome)) {
                            local.state = OfflineOperation.REJECTED;
                            local.failure = outcome;
                            queue.update(local);
                        }
                    }
                }
                save("offline_conflicts", open);
            });
        }
    }

    public LiveData<List<JsonObject>> observeServerConflicts() {
        return observe("offline_conflicts", new TypeToken<List<JsonObject>>() {}.getType());
    }

    public LiveData<Appartement> observeApartment(int id) {
        if (id > 0) return observe("apartment/" + id, Appartement.class);
        return Transformations.switchMap(database.offlineOperationDao().observeReconciled(
                session.getCurrentUserId(), OfflineWrites.APARTMENT, id), resolved ->
                observe("apartment/" + (resolved == null ? id : resolved), Appartement.class));
    }

    public LiveData<Integer> observeAgencyScope() {
        return observe("offline_agency", Integer.class);
    }

    public LiveData<Boolean> observeConcierge() {
        return observe("account_concierge", Boolean.class);
    }

    public void saveAccountScope(int agency, boolean concierge) {
        if (agency <= 0) return;
        synchronized (session) {
            if (!session.isSessionActive(generation)) return;
            database.runInTransaction(() -> {
                int user = session.getCurrentUserId();
                ScheduleSnapshot previous = snapshots.find("offline_agency");
                if (previous != null && !previous.payload.equals(Integer.toString(agency))) {
                    database.offlineOperationDao().quarantineOtherAgencies(user, agency);
                    database.offlineOperationDao().clearOtherProjections(user, agency);
                    database.appartementDao().replaceForUser(user, List.of());
                    snapshots.deleteMatching("%");
                }
                ScheduleSnapshot previousRole = snapshots.find("account_concierge");
                if (previousRole != null && Boolean.parseBoolean(previousRole.payload) != concierge) {
                    snapshots.deleteMatching(DirectoryRepository.CACHE_KEY);
                    snapshots.deleteMatching(OWNERS);
                }
                save("account_concierge", concierge);
                save("offline_agency", agency);
            });
        }
    }

    public LiveData<List<CatalogService>> observeCatalog() {
        return observe(CATALOG, CATALOG_TYPE);
    }

    public LiveData<List<Proprietaire>> observeOwners() {
        return observe(OWNERS, OWNERS_TYPE);
    }

    public LiveData<LocationDetail> observeLocation(int id) {
        if (id > 0) return observe(LOCATION_PREFIX + id, LocationDetail.class);
        return Transformations.switchMap(database.offlineOperationDao().observeReconciled(
                session.getCurrentUserId(), OfflineWrites.RENTAL, id), resolved ->
                observe(LOCATION_PREFIX + (resolved == null ? id : resolved), LocationDetail.class));
    }

    private static boolean validLocation(LocationDetail location, int id) {
        return location != null && location.getId() == id && location.getDateDebut() != null
                && location.getDateFin() != null && !location.getDateFin().before(location.getDateDebut())
                && location.getServices() != null;
    }

    private void save(String key, Object value) {
        snapshots.save(new ScheduleSnapshot(key, gson.toJson(value)));
    }

    private <T> LiveData<T> observe(String key, Type type) {
        return Transformations.map(snapshots.observe(key),
                row -> row == null ? null : gson.fromJson(row.payload, type));
    }
}
