package com.ShinKaruma.conciergerie.repository;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshot;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Appartement;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.ShinKaruma.conciergerie.pojo.Locataire;
import com.ShinKaruma.conciergerie.pojo.Location;
import com.ShinKaruma.conciergerie.pojo.PlanningDay;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.ShinKaruma.conciergerie.pojo.PlanningEvent;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Function;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class ScheduleRepository {
    private static final String TAG = "ScheduleRepository";
    private static final String PLANNING = "planning";
    private static final String CALENDAR = "calendar";
    private static final Type PLANNING_TYPE = new TypeToken<List<PlanningDaySummary>>() {}.getType();
    private static final Type CALENDAR_TYPE = new TypeToken<List<CalendarEvent>>() {}.getType();

    private final SessionManager session;
    private final long generation;
    private final AppDatabase database;
    private final APIInterface api;
    private final Gson gson = new Gson();

    public ScheduleRepository(SessionManager session, long generation, APIInterface api) {
        this.session = session;
        this.generation = generation;
        this.database = session.getDatabase(generation);
        this.api = api;
    }

    public LiveData<List<PlanningDaySummary>> observePlanning() {
        return observe(PLANNING, PLANNING_TYPE);
    }

    public List<PlanningDaySummary> readCachedPlanning() {
        ScheduleSnapshot snapshot = database.scheduleSnapshotDao().find(PLANNING);
        return snapshot == null ? null : gson.fromJson(snapshot.payload, PLANNING_TYPE);
    }

    public List<PlanningDaySummary> savePlanningForReminders(List<PlanningDay> planning, long revision) {
        List<PlanningDaySummary> summaries = summarizePlanning(planning);
        synchronized (session) {
            if (!session.isSessionActive(generation) || revision != session.getWriteRevision()) return null;
            database.scheduleSnapshotDao().save(new ScheduleSnapshot(PLANNING, gson.toJson(summaries)));
        }
        return summaries;
    }

    public LiveData<List<CalendarEvent>> observeCalendar() {
        return observe(CALENDAR, CALENDAR_TYPE);
    }

    public Call<?> refreshPlanning() {
        return refresh(PLANNING, api.getPlanning(), ScheduleRepository::summarizePlanning);
    }

    public Call<?> refreshCalendar(LocalDate today) {
        return refresh(CALENDAR, calendarCall(today), ScheduleRepository::validateCalendar);
    }

    Call<List<CalendarEvent>> calendarCall(LocalDate today) {
        YearMonth current = YearMonth.from(today);
        return api.getCalendar(current.minusMonths(3).atDay(1).toString(),
                current.plusMonths(3).plusMonths(1).atDay(1).toString());
    }

    void saveForSync(List<PlanningDaySummary> planning, List<CalendarEvent> calendar) {
        database.scheduleSnapshotDao().save(new ScheduleSnapshot(PLANNING, gson.toJson(planning)));
        database.scheduleSnapshotDao().save(new ScheduleSnapshot(CALENDAR, gson.toJson(calendar)));
    }

    public void discardLocation(int id) {
        removeMatching(PLANNING, PLANNING_TYPE, (List<PlanningDaySummary> days) -> {
            boolean changed = false;
            for (PlanningDaySummary day : days) {
                changed |= day.events.removeIf(event -> event.locationId == id);
            }
            if (changed) {
                days.removeIf(day -> day.events.isEmpty());
            }
            return changed;
        });
        removeMatching(CALENDAR, CALENDAR_TYPE,
                (List<CalendarEvent> events) -> events.removeIf(event -> event.id == id));
    }

    private <T> void removeMatching(String kind, Type type, java.util.function.Predicate<List<T>> remove) {
        ScheduleSnapshot snapshot = database.scheduleSnapshotDao().find(kind);
        if (snapshot != null) {
            List<T> events = gson.fromJson(snapshot.payload, type);
            if (remove.test(events)) {
                database.scheduleSnapshotDao().save(new ScheduleSnapshot(kind, gson.toJson(events)));
            }
        }
    }

    private <T> LiveData<List<T>> observe(String kind, Type type) {
        return Transformations.map(database.scheduleSnapshotDao().observe(kind),
                snapshot -> snapshot == null ? null : gson.fromJson(snapshot.payload, type));
    }

    private <T, R> Call<List<T>> refresh(String kind, Call<List<T>> call, Function<List<T>, List<R>> map) {
        long revision = session.getWriteRevision();
        call.enqueue(new Callback<List<T>>() {
            @Override
            public void onResponse(Call<List<T>> call, Response<List<T>> response) {
                List<T> events = response.body();
                if (!response.isSuccessful() || events == null || call.isCanceled()
                        || !session.isSessionActive(generation)) {
                    return;
                }
                database.getTransactionExecutor().execute(() -> {
                    try {
                        ScheduleSnapshot snapshot = new ScheduleSnapshot(kind, gson.toJson(map.apply(events)));
                        synchronized (session) {
                            if (!call.isCanceled() && session.isSessionActive(generation) && revision == session.getWriteRevision()) {
                                database.scheduleSnapshotDao().save(snapshot);
                            }
                        }
                    } catch (RuntimeException error) {
                        Log.w(TAG, "Could not update " + kind + " cache", error);
                    }
                });
            }

            @Override
            public void onFailure(Call<List<T>> call, Throwable error) {
                // Keep the last complete response available for offline reads.
            }
        });
        return call;
    }

    static List<PlanningDaySummary> summarizePlanning(List<PlanningDay> days) {
        List<PlanningDaySummary> summaries = new ArrayList<>(days.size());
        for (PlanningDay day : days) {
            String date = LocalDate.parse(day.getDate()).toString();
            List<PlanningDaySummary.Event> events = new ArrayList<>(day.getEvents().size());
            for (PlanningEvent event : day.getEvents()) {
                Location location = event.getLocation();
                Appartement appartement = location.getAppartement();
                Locataire tenant = location.getLocataire();
                Date eventDate = event.getDate();
                if (eventDate == null) {
                    eventDate = "ARRIVEE".equals(event.getType()) ? location.getDateDebut() : location.getDateFin();
                }
                events.add(new PlanningDaySummary.Event(location.getId(), event.getType(),
                        appartement.getNom(), tenant == null ? null : joinLabel(tenant.getPrenom(), tenant.getNom()),
                        joinLabel(appartement.getNumero(), appartement.getLieu()),
                        eventDate == null ? null : eventDate.getTime(), event.getNombreServicesPrevus()));
            }
            summaries.add(new PlanningDaySummary(date, events));
        }
        return summaries;
    }

    private static String joinLabel(String first, String second) {
        return ((first == null ? "" : first) + " " + (second == null ? "" : second)).trim();
    }

    static List<CalendarEvent> validateCalendar(List<CalendarEvent> events) {
        for (CalendarEvent event : events) {
            if (LocalDate.parse(event.end).isBefore(LocalDate.parse(event.start))) {
                throw new IllegalArgumentException("Calendar event ends before it starts");
            }
        }
        return events;
    }
}
