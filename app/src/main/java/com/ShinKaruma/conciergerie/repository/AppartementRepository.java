package com.ShinKaruma.conciergerie.repository;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.lifecycle.LiveData;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.AppartementDao;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.database.AppartementWithLocations;
import com.ShinKaruma.conciergerie.database.LocationEntity;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Appartement;
import com.ShinKaruma.conciergerie.pojo.Location;
import com.ShinKaruma.conciergerie.pojo.Proprietaire;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class AppartementRepository {
    private static final String TAG = "AppartementRepository";

    private final SessionManager session;
    private final long generation;
    private final int userId;
    private final AppDatabase database;
    private final APIInterface api;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public AppartementRepository(SessionManager session, long generation, APIInterface api) {
        this.session = session;
        this.generation = generation;
        this.api = api;
        synchronized (session) {
            database = session.getDatabase(generation);
            userId = session.getCurrentUserId();
        }
    }

    public LiveData<List<AppartementEntity>> observeAppartements() {
        return database.appartementDao().observeForUser(userId);
    }

    public Call<Void> deleteAppartement(int serverId, Consumer<Integer> onResult) {
        Call<Void> call = api.deleteAppartement(serverId);
        call.enqueue(new Callback<Void>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (!response.isSuccessful()) {
                    deliver(response.code());
                    return;
                }
                database.getTransactionExecutor().execute(() -> {
                    try {
                        synchronized (session) {
                            if (!session.isSessionActive(generation)) {
                                return;
                            }
                            database.runInTransaction(() -> {
                                AppartementDao dao = database.appartementDao();
                                AppartementEntity row = dao.findByServerId(userId, serverId);
                                if (row != null) {
                                    dao.deleteLocations(row.id);
                                    dao.delete(row);
                                }
                            });
                        }
                    } catch (RuntimeException error) {
                        Log.w(TAG, "Could not remove the cached apartment", error);
                    }
                    deliver(response.code());
                });
            }

            @Override
            public void onFailure(Call<Void> call, Throwable error) {
                deliver(0);
            }

            private void deliver(int code) {
                mainHandler.post(() -> {
                    if (!call.isCanceled() && session.isSessionActive(generation)) {
                        onResult.accept(code);
                    }
                });
            }
        });
        return call;
    }

    public LiveData<AppartementWithLocations> observeDetails(int serverId) {
        if (serverId > 0) return database.appartementDao().observeDetails(userId, serverId);
        return androidx.lifecycle.Transformations.switchMap(database.offlineOperationDao().observeReconciled(
                userId, OfflineWrites.APARTMENT, serverId), remote ->
                database.appartementDao().observeDetails(userId, remote == null ? serverId : remote));
    }

    void saveCompleteSync(List<Appartement> apartments, List<Appartement> details) {
        database.scheduleSnapshotDao().deleteMatching("apartment/%");
        database.appartementDao().replaceForUser(userId, toCacheRows(apartments));
        for (Appartement detail : details) {
            saveDetails(detail.getId(), detail);
        }
    }

    public Call<Appartement> refreshDetails(int serverId, Consumer<Boolean> onResult) {
        return refresh(api.getAppartementById(serverId),
                appartement -> saveDetails(serverId, appartement), onResult);
    }

    private <T> Call<T> refresh(Call<T> call, Consumer<T> save, Consumer<Boolean> onResult) {
        call.enqueue(new Callback<T>() {
            @Override
            public void onResponse(Call<T> call, Response<T> response) {
                T body = response.body();
                if (!response.isSuccessful() || body == null) {
                    report(call, onResult, false);
                    return;
                }

                database.getTransactionExecutor().execute(() -> {
                    if (call.isCanceled() || !session.isSessionActive(generation)) {
                        return;
                    }
                    try {
                        synchronized (session) {
                            if (call.isCanceled() || !session.isSessionActive(generation)) {
                                return;
                            }
                            if (OfflineWrites.preservesLocalView(database, userId)) return;
                            save.accept(body);
                        }
                        report(call, onResult, true);
                    } catch (RuntimeException error) {
                        Log.w(TAG, "Could not update the apartments cache", error);
                        report(call, onResult, false);
                    }
                });
            }

            @Override
            public void onFailure(Call<T> call, Throwable error) {
                report(call, onResult, false);
            }
        });
        return call;
    }

    private void report(Call<?> call, Consumer<Boolean> onResult, boolean success) {
        mainHandler.post(() -> {
            if (!call.isCanceled() && session.isSessionActive(generation)) {
                onResult.accept(success);
            }
        });
    }

    private List<AppartementEntity> toCacheRows(List<Appartement> appartements) {
        List<AppartementEntity> rows = new ArrayList<>(appartements.size());
        Set<Integer> ids = new HashSet<>();
        for (Appartement appartement : appartements) {
            if (appartement == null || appartement.getId() <= 0 || !ids.add(appartement.getId())) {
                throw new IllegalArgumentException("Invalid apartment in API response");
            }

            rows.add(toCacheRow(appartement));
        }
        return rows;
    }

    private AppartementEntity toCacheRow(Appartement appartement) {
        AppartementEntity row = new AppartementEntity();
        row.userId = userId;
        row.serverId = appartement.getId();
        row.name = appartement.getNom();
        row.address = appartement.getAdresse();
        Proprietaire owner = appartement.getProprietaire();
        row.ownerName = owner != null && owner.getUser() != null ? owner.toString() : null;
        row.ownerColor = owner == null ? null : owner.getCouleur();
        row.kitsAvailable = appartement.getNbKitsDispo();
        row.occupied = appartement.isOccupe();
        return row;
    }

    private void saveDetails(int serverId, Appartement appartement) {
        if (appartement.getId() != serverId || appartement.getLocations() == null) {
            throw new IllegalArgumentException("Invalid apartment detail response");
        }

        List<LocationEntity> stays = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Location location : appartement.getLocations()) {
            addStay(stays, seen, location);
        }
        Location active = appartement.getLocationActive();
        if (active != null && !seen.contains(active.getId())) {
            addStay(stays, seen, active);
        }

        AppartementEntity updated = toCacheRow(appartement);
        updated.detailsSynced = true;
        database.runInTransaction(() -> {
            database.scheduleSnapshotDao().save(new com.ShinKaruma.conciergerie.database.ScheduleSnapshot(
                    "apartment/" + serverId, new com.google.gson.Gson().toJson(appartement)));
            AppartementDao apartments = database.appartementDao();
            AppartementEntity cached = apartments.findByServerId(userId, serverId);
            if (cached == null) {
                updated.id = Math.toIntExact(apartments.insertDetails(updated));
            } else {
                updated.id = cached.id;
                apartments.update(updated);
            }
            database.locationDao().replaceForAppartement(updated.id, stays);
        });
    }

    private static void addStay(List<LocationEntity> stays, Set<Integer> seen, Location location) {
        if (location == null || location.getId() <= 0 || !seen.add(location.getId())
                || location.getDateDebut() == null || location.getDateFin() == null
                || location.getDateFin().before(location.getDateDebut())) {
            throw new IllegalArgumentException("Invalid stay in apartment detail response");
        }
        LocationEntity stay = new LocationEntity();
        stay.serverId = location.getId();
        stay.startDate = location.getDateDebut();
        stay.endDate = location.getDateFin();
        stay.tenantName = location.getLocataire() == null ? null : location.getLocataire().toString();
        stay.displayOrder = stays.size();
        stays.add(stay);
    }
}
