package com.ShinKaruma.conciergerie.repository;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.database.LocationEntity;
import com.ShinKaruma.conciergerie.database.OfflineOperation;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshot;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.pojo.LocationServiceSummary;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class RentalProjection {
    static final String LOCATION_PREFIX = "location/";
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final AppDatabase db;
    private final int user;
    private final Gson gson = new Gson();

    RentalProjection(AppDatabase db, int user) {
        this.db = db;
        this.user = user;
    }

    boolean hasSnapshot(int id) {
        return db.scheduleSnapshotDao().find(LOCATION_PREFIX + id) != null;
    }

    JsonObject read(int id) {
        ScheduleSnapshot snapshot = db.scheduleSnapshotDao().find(LOCATION_PREFIX + id);
        if (snapshot == null) throw new IllegalStateException("No cached rental detail");
        JsonObject detail = JsonParser.parseString(snapshot.payload).getAsJsonObject();
        if (!detail.has("appartement") || !detail.getAsJsonObject("appartement").has("id")) {
            throw new IllegalStateException("Refresh required before editing a legacy rental");
        }
        return detail;
    }

    void prepareCreation(int aptId, JsonObject detail) {
        AppartementEntity apartment = db.appartementDao().findByServerId(user, aptId);
        if (apartment == null) throw new IllegalStateException("Apartment unavailable");
        JsonObject label = new JsonObject();
        label.addProperty("id", aptId);
        label.addProperty("nom", apartment.name);
        detail.remove("appartementId");
        detail.add("appartement", label);
        detail.add("services", new JsonArray());
    }

    void remove(int id) {
        db.locationDao().deleteByServerId(id);
        db.scheduleSnapshotDao().deleteMatching(LOCATION_PREFIX + id);
        removeFromSchedules(id);
    }

    void apply(OfflineOperation operation) {
        int id = OfflineWrites.ASSIGNMENT.equals(operation.entity) ? operation.parentId : operation.localId;
        removeFromSchedules(id);
        if (operation.proposed == null) {
            db.locationDao().deleteByServerId(operation.localId);
            db.scheduleSnapshotDao().deleteMatching(LOCATION_PREFIX + operation.localId);
            updateOccupied(operation.parentId);
            return;
        }

        JsonObject proposal = JsonParser.parseString(operation.proposed).getAsJsonObject();
        JsonObject label = proposal.getAsJsonObject("appartement");
        int aptId = label.get("id").getAsInt();
        AppartementEntity apartment = db.appartementDao().findByServerId(user, aptId);
        if (apartment == null && aptId < 0) {
            Integer mapped = db.offlineOperationDao().remoteId(user, OfflineWrites.APARTMENT, aptId);
            if (mapped != null) {
                label.addProperty("id", mapped);
                apartment = db.appartementDao().findByServerId(user, mapped);
            }
        }
        LocationDetail detail = gson.fromJson(proposal, LocationDetail.class);
        db.scheduleSnapshotDao().save(new ScheduleSnapshot(LOCATION_PREFIX + id, proposal.toString()));
        if (apartment == null) return;

        List<LocationEntity> stays = db.locationDao().findForAppartement(apartment.id);
        LocationEntity row = stays.stream().filter(stay -> stay.serverId == id).findFirst().orElse(null);
        if (row == null) {
            row = new LocationEntity();
            row.serverId = id;
            row.appartementId = apartment.id;
            row.displayOrder = stays.size();
        }
        row.startDate = detail.getDateDebut();
        row.endDate = detail.getDateFin();
        row.tenantName = detail.getLocataire() == null ? null : detail.getLocataire().toString();
        db.locationDao().upsertAll(List.of(row));
        updateOccupied(detail.getAppartementId());
        addToSchedules(apartment, detail, row);
    }

    private void updateOccupied(int id) {
        AppartementEntity apartment = db.appartementDao().findByServerId(user, id);
        if (apartment == null) return;
        long now = System.currentTimeMillis();
        apartment.occupied = db.locationDao().findForAppartement(apartment.id).stream()
                .anyMatch(stay -> stay.startDate.getTime() <= now && now < stay.endDate.getTime());
        db.appartementDao().update(apartment);
    }

    private void removeFromSchedules(int id) {
        List<PlanningDaySummary> planning = loadPlanning();
        for (PlanningDaySummary day : planning) {
            day.events.removeIf(event -> event.locationId == id);
        }
        planning.removeIf(day -> day.events.isEmpty());
        List<CalendarEvent> calendar = loadCalendar();
        calendar.removeIf(event -> event.id == id);
        saveSchedules(planning, calendar);
    }

    private void addToSchedules(AppartementEntity apartment, LocationDetail detail, LocationEntity row) {
        List<PlanningDaySummary> planning = loadPlanning();
        int planned = (int) detail.getServices().stream().map(LocationServiceSummary::getStatut)
                .filter("PREVUE"::equals).count();
        addPlanningEvent(planning, apartment, row, planned, "ARRIVEE", row.startDate.getTime());
        addPlanningEvent(planning, apartment, row, planned, "DEPART", row.endDate.getTime());
        planning.sort(Comparator.comparing(day -> day.date));

        List<CalendarEvent> calendar = loadCalendar();
        CalendarEvent event = new CalendarEvent();
        event.id = detail.getId();
        event.start = row.startDate.toInstant().atZone(PARIS).toLocalDate().toString();
        event.end = row.endDate.toInstant().atZone(PARIS).toLocalDate().toString();
        event.appartementNom = apartment.name;
        event.proprietaireString = apartment.ownerName;
        event.proprietaireColor = apartment.ownerColor;
        calendar.add(event);
        saveSchedules(planning, calendar);
    }

    private static void addPlanningEvent(List<PlanningDaySummary> days, AppartementEntity apartment,
                                         LocationEntity row, int planned, String type, long time) {
        String date = java.time.Instant.ofEpochMilli(time).atZone(PARIS).toLocalDate().toString();
        PlanningDaySummary day = days.stream().filter(existing -> date.equals(existing.date)).findFirst().orElse(null);
        if (day == null) {
            day = new PlanningDaySummary(date, new ArrayList<>());
            days.add(day);
        }
        day.events.add(new PlanningDaySummary.Event(row.serverId, type, apartment.name, row.tenantName,
                apartment.address, time, planned));
        day.events.sort(Comparator.comparing(event -> event.eventTimeMillis,
                Comparator.nullsLast(Comparator.naturalOrder())));
    }

    private List<PlanningDaySummary> loadPlanning() {
        ScheduleSnapshot snapshot = db.scheduleSnapshotDao().find(ScheduleRepository.PLANNING);
        return snapshot == null ? new ArrayList<>() : gson.fromJson(snapshot.payload, ScheduleRepository.PLANNING_TYPE);
    }

    private List<CalendarEvent> loadCalendar() {
        ScheduleSnapshot snapshot = db.scheduleSnapshotDao().find(ScheduleRepository.CALENDAR);
        return snapshot == null ? new ArrayList<>() : gson.fromJson(snapshot.payload, ScheduleRepository.CALENDAR_TYPE);
    }

    private void saveSchedules(List<PlanningDaySummary> planning, List<CalendarEvent> calendar) {
        db.scheduleSnapshotDao().save(new ScheduleSnapshot(ScheduleRepository.PLANNING, gson.toJson(planning)));
        db.scheduleSnapshotDao().save(new ScheduleSnapshot(ScheduleRepository.CALENDAR, gson.toJson(calendar)));
    }
}
