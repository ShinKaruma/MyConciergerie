package com.ShinKaruma.conciergerie.repository;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.lifecycle.LiveData;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.Appartement;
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

    public Call<List<Appartement>> refresh(Consumer<Boolean> onResult) {
        Call<List<Appartement>> call = api.getAppartements();
        call.enqueue(new Callback<List<Appartement>>() {
            @Override
            public void onResponse(Call<List<Appartement>> call, Response<List<Appartement>> response) {
                List<Appartement> appartements = response.body();
                if (!response.isSuccessful() || appartements == null) {
                    report(call, onResult, false);
                    return;
                }

                database.getTransactionExecutor().execute(() -> {
                    if (call.isCanceled() || !session.isSessionActive(generation)) {
                        return;
                    }
                    try {
                        List<AppartementEntity> rows = toCacheRows(appartements);
                        synchronized (session) {
                            if (call.isCanceled() || !session.isSessionActive(generation)) {
                                return;
                            }
                            database.appartementDao().replaceForUser(userId, rows);
                        }
                        report(call, onResult, true);
                    } catch (RuntimeException error) {
                        Log.w(TAG, "Could not update the apartments cache", error);
                        report(call, onResult, false);
                    }
                });
            }

            @Override
            public void onFailure(Call<List<Appartement>> call, Throwable error) {
                report(call, onResult, false);
            }
        });
        return call;
    }

    private void report(Call<List<Appartement>> call, Consumer<Boolean> onResult, boolean success) {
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

            AppartementEntity row = new AppartementEntity();
            row.userId = userId;
            row.serverId = appartement.getId();
            row.name = appartement.getNom();
            row.address = appartement.getAdresse();
            Proprietaire owner = appartement.getProprietaire();
            row.ownerName = owner != null && owner.getUser() != null ? owner.toString() : null;
            row.kitsAvailable = appartement.getNbKitsDispo();
            row.occupied = appartement.isOccupe();
            rows.add(row);
        }
        return rows;
    }
}
