package com.ShinKaruma.conciergerie.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.ShinKaruma.conciergerie.database.ScheduleSnapshot;
import com.ShinKaruma.conciergerie.database.ScheduleSnapshotDao;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Page;
import com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Snapshot;
import com.google.gson.Gson;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import retrofit2.Response;

public final class DirectoryRepository {
    static final String CACHE_KEY = "agency_directory";

    private final SessionManager session;
    private final long generation;
    private final ScheduleSnapshotDao snapshots;
    private final APIInterface api;
    private final Gson gson = new Gson();

    public DirectoryRepository(SessionManager session, long generation, APIInterface api) {
        this.session = session;
        this.generation = generation;
        this.api = api;
        this.snapshots = session.getDatabase(generation).scheduleSnapshotDao();
    }

    public LiveData<Snapshot> observe() {
        return Transformations.map(snapshots.observe(CACHE_KEY), row -> {
            Snapshot data = decode(row);
            synchronized (session) {
                String scope = session.getDirectoryScope(generation);
                return data != null && scope != null && scope.equals(data.scope()) && accountMatches(data.agency())
                        ? data : null;
            }
        });
    }

    public void refresh(OutboundSync.Transport transport) throws IOException {
        String scope = session.getDirectoryScope(generation);
        if (scope == null) return;
        Agency agency = read(transport.exchange(api.getCurrentAgency()), scope);
        if (agency == null) return;
        if (!accountMatches(agency)) {
            invalidate(scope);
            return;
        }

        if (!agency.compte().peutInviter()) {
            synchronized (session) {
                if (!scope.equals(session.getDirectoryScope(generation))) return;
                Snapshot previous = decode(snapshots.find(CACHE_KEY));
                if (previous != null && scope.equals(previous.scope()) && previous.agency().compte().peutInviter()) {
                    snapshots.deleteMatching(CACHE_KEY);
                }
            }
        }

        List<Contact> staff = new ArrayList<>();
        List<Contact> owners = new ArrayList<>();
        for (int page = 1; ; page++) {
            Page contacts = read(transport.exchange(api.getAgencyContacts(page)), scope);
            if (contacts == null) return;
            append(staff, contacts.concierges());
            if (agency.compte().isConcierge()) {
                append(owners, contacts.proprietaires());
            } else if (contacts.proprietaires() == null || !contacts.proprietaires().isEmpty()
                    || staff.stream().anyMatch(contact -> !"ACTIVE".equals(contact.statut()))) {
                invalidate(scope);
                return;
            }

            if (!contacts.hasMore()) break;
            if (contacts.concierges().isEmpty() && contacts.proprietaires().isEmpty()) {
                throw new IOException("Incomplete directory");
            }
        }

        synchronized (session) {
            if (scope.equals(session.getDirectoryScope(generation)) && accountMatches(agency)) {
                snapshots.save(new ScheduleSnapshot(CACHE_KEY, gson.toJson(
                        new Snapshot(scope, System.currentTimeMillis(), agency, staff, owners))));
            }
        }
    }

    private Snapshot decode(ScheduleSnapshot row) {
        if (row == null) return null;
        try {
            Snapshot data = gson.fromJson(row.payload, Snapshot.class);
            return data != null && data.agency() != null && data.agency().compte() != null
                    && data.concierges() != null && data.proprietaires() != null ? data : null;
        } catch (RuntimeException ignored) {
            // Invalid snapshots cannot authorize access.
            return null;
        }
    }

    private boolean accountMatches(Agency agency) {
        if (agency == null || agency.id() <= 0 || agency.compte() == null
                || !Objects.equals(session.getCurrentUserId(), agency.compte().id())) return false;
        String type = agency.compte().type();
        if (!"CONCIERGE".equals(type) && !"PROPRIETAIRE".equals(type)) return false;
        var current = session.getCurrentUser();
        return current == null || (current.getConciergerie() != null
                && current.getConciergerie().getId() == agency.id() && Objects.equals(current.getType(), type));
    }

    private static void append(List<Contact> target, List<Contact> next) throws IOException {
        if (next == null) throw new IOException("Incomplete directory page");
        int previous = target.isEmpty() ? 0 : target.get(target.size() - 1).id();
        for (Contact contact : next) {
            if (contact == null || contact.id() <= previous) throw new IOException("Invalid directory order");
            target.add(contact);
            previous = contact.id();
        }
    }

    private <T> T read(Response<T> response, String scope) throws IOException {
        if (response.errorBody() != null) response.errorBody().close();
        if (response.code() == 401 || response.code() == 403 || response.code() == 404) {
            invalidate(scope);
            return null;
        }
        if (!response.isSuccessful() || response.body() == null) throw new IOException("Directory unavailable");
        return response.body();
    }

    private void invalidate(String scope) {
        synchronized (session) {
            if (scope.equals(session.getDirectoryScope(generation))) snapshots.deleteMatching(CACHE_KEY);
        }
    }
}
