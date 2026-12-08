package com.ShinKaruma.conciergerie.services;

import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.pojo.User;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class CatalogLoader {
    private final APIInterface api;
    private final SessionManager session;
    private final long generation;
    private final Set<Integer> seen = new HashSet<>();
    private final List<CatalogService> active = new ArrayList<>();
    private Call<List<CatalogService>> current;

    public CatalogLoader(APIInterface api, SessionManager session) {
        this.api = api;
        this.session = session;
        this.generation = session.getSessionGeneration();
    }

    public void load(Consumer<List<CatalogService>> onResult) {
        cancel();
        seen.clear();
        active.clear();
        loadPage(1, onResult);
    }

    private void loadPage(int page, Consumer<List<CatalogService>> onResult) {
        current = api.getServices(page);
        current.enqueue(new Callback<List<CatalogService>>() {
            @Override
            public void onResponse(Call<List<CatalogService>> call, Response<List<CatalogService>> response) {
                if (!isCurrent(call)) {
                    return;
                }
                List<CatalogService> services = response.body();
                if (!response.isSuccessful() || services == null) {
                    onResult.accept(null);
                    return;
                }
                int previousCount = seen.size();
                for (CatalogService service : services) {
                    if (service != null && service.getId() > 0 && seen.add(service.getId())
                            && service.isActif() && !service.toString().trim().isEmpty()) {
                        active.add(service);
                    }
                }
                if (seen.size() > previousCount) {
                    loadPage(page + 1, onResult);
                } else {
                    active.sort(Comparator.comparing(CatalogService::toString, String.CASE_INSENSITIVE_ORDER));
                    onResult.accept(new ArrayList<>(active));
                }
            }

            @Override
            public void onFailure(Call<List<CatalogService>> call, Throwable error) {
                if (isCurrent(call)) {
                    onResult.accept(null);
                }
            }
        });
    }

    private boolean isCurrent(Call<?> call) {
        return current == call && !call.isCanceled() && session.isGenerationCurrent(generation);
    }

    public void cancel() {
        if (current != null) {
            current.cancel();
            current = null;
        }
    }

    static boolean canManage(SessionManager session) {
        User user = session.getCurrentUser();
        return user != null && "CONCIERGE".equals(user.getType());
    }
}
