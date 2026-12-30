package com.ShinKaruma.conciergerie.repository;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.network.TokenPair;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.ResponseBody;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BusinessSyncRepositoryTest {
    private static final String LOCATION_DATES = "\"dateDebut\":\"2026-12-11T10:00:00+00:00\","
            + "\"dateFin\":\"2026-12-13T10:00:00+00:00\"";
    private Context context;
    private SessionManager sessions;
    private long generation;
    private AppDatabase database;

    @Before
    public void start() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        sessions = SessionManager.getInstance(context);
        generation = signIn(8512);
        database = sessions.getDatabase(generation);
        database.scheduleSnapshotDao().save(new com.ShinKaruma.conciergerie.database.ScheduleSnapshot("offline_agency", "17"));
    }

    @After
    public void finish() {
        sessions.clear();
        context.deleteDatabase("myconciergerie_user_8512.db");
        context.deleteDatabase("myconciergerie_user_8513.db");
    }

    @Test
    public void fetchesAllPagesAndStoresDetailsBeforeOpeningScreens() throws IOException {
        List<String> requests = new ArrayList<>();
        refresh(url -> {
            requests.add(url.encodedPath() + "?" + url.query());
            return fixture(url);
        });
        assertTrue(requests.contains("/api/appartements?page=3"));
        assertTrue(requests.contains("/api/proprietaires?page=3"));
        assertTrue(requests.contains("/api/services?page=3"));
        assertTrue(database.appartementDao().findByServerId(8512, 11).detailsSynced);
        assertTrue(database.appartementDao().findByServerId(8512, 12).detailsSynced);
        assertTrue(snapshot("location/101").contains("Fictif"));
        assertTrue(snapshot("service_catalog").contains("Linge"));
        assertTrue(snapshot("property_owners").contains("123"));
        assertEquals("[]", snapshot("planning"));
        assertEquals("[]", snapshot("calendar"));
        assertNotNull(snapshot("last_business_sync"));
    }

    @Test
    public void interruptedOrRepeatedPageKeepsThePreviousCompleteCache() throws IOException {
        refresh(this::fixture);
        String previousSync = snapshot("last_business_sync");
        String previousOwners = snapshot("property_owners");

        expectFailure(url -> url.encodedPath().equals("/api/services") && "2".equals(url.queryParameter("page"))
                ? null : fixture(url));
        expectFailure(url -> url.encodedPath().equals("/api/appartements") && "2".equals(url.queryParameter("page"))
                ? "[{\"id\":11,\"nom\":\"duplicate\"}]" : fixture(url));

        assertEquals(previousSync, snapshot("last_business_sync"));
        assertEquals(previousOwners, snapshot("property_owners"));
        assertEquals(2, database.appartementDao().findForUser(8512).size());
        assertNotNull(snapshot("location/101"));
    }

    @Test
    public void confirmedServerRemovalUpdatesApartmentsAndRentalsTogether() throws IOException {
        refresh(this::fixture);
        refresh(url -> url.encodedPath().equals("/api/appartements") ? "[]" : fixture(url));
        assertTrue(database.appartementDao().findForUser(8512).isEmpty());
        assertNull(database.scheduleSnapshotDao().find("location/101"));
        assertNotNull(snapshot("last_business_sync"));
    }

    @Test
    public void responseFromPreviousAccountCannotPopulateNewCache() throws IOException {
        refresh(this::fixture);
        expectFailure(url -> {
            if (url.encodedPath().equals("/api/locations/101")) signIn(8513);
            return fixture(url);
        });
        AppDatabase next = sessions.getDatabase(sessions.getSessionGeneration());
        assertTrue(next.appartementDao().findForUser(8513).isEmpty());
        assertNull(next.scheduleSnapshotDao().find("last_business_sync"));
    }

    @Test
    public void schedulesOnePeriodicConnectedJobAndCancelsItOnLogout() {
        BusinessSync.schedule(context);
        BusinessSync.schedule(context);
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        List<JobInfo> scheduled = scheduler.getAllPendingJobs();
        List<JobInfo> syncJobs = new ArrayList<>();
        for (JobInfo job : scheduled) {
            if (job.getService().getClassName().endsWith(".BusinessSyncJob")) syncJobs.add(job);
        }
        assertEquals(1, syncJobs.size());
        JobInfo job = syncJobs.get(0);
        assertTrue(job.isPeriodic());
        assertTrue(job.isPersisted());
        assertNotNull(job.getRequiredNetwork());
        assertEquals(TimeUnit.MINUTES.toMillis(15), job.getIntervalMillis());
        assertEquals(TimeUnit.MINUTES.toMillis(5), BusinessSync.FOREGROUND_INTERVAL);
        sessions.clear();
        assertNull(scheduler.getPendingJob(job.getId()));
    }

    @Test
    public void persistsRentalAndCausalEditsAcrossLogoutAndLostResponse() throws Exception {
        refresh(this::fixture);
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        java.time.Instant date = java.time.Instant.parse("2026-12-17T10:00:00Z");
        assertTrue(queue(done -> writes.createRental(11,
                new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                        11, date, date.plusSeconds(3600), "Fictif", "", ""), done)));
        var outbox = database.offlineOperationDao();
        var creation = outbox.projections(8512).get(0);
        int local = creation.localId;
        assertTrue(local < 0);
        assertTrue(snapshot("location/" + local).contains("Fictif"));
        assertTrue(snapshot("planning").contains(Integer.toString(local)));

        assertTrue(queue(done -> writes.editRental(local,
                new com.ShinKaruma.conciergerie.adders.LocationDates(date, date.plusSeconds(7200)), done)));
        assertFalse(queue(done -> writes.createRental(9876, new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                9876, date, date.plusSeconds(3600), "", "", ""), done)));
        assertEquals(2, outbox.projections(8512).size());
        refresh(this::fixture);
        assertTrue(snapshot("location/" + local).contains("12:00:00Z"));
        assertTrue(snapshot("calendar").contains(Integer.toString(local)));

        sessions.clear();
        long other = signIn(8513);
        assertTrue(sessions.getDatabase(other).offlineOperationDao().projections(8513).isEmpty());
        generation = signIn(8512);
        database = sessions.getDatabase(generation);
        outbox = database.offlineOperationDao();
        assertEquals(creation.operationId, outbox.projections(8512).get(0).operationId);
        assertNotNull(snapshot("location/" + local));

        APIInterface api = new Retrofit.Builder().baseUrl("https://sync.test/api/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        OutboundSync sync = new OutboundSync(sessions, generation, api, 17);
        var sending = outbox.projections(8512).get(0);
        sending.state = com.ShinKaruma.conciergerie.database.OfflineOperation.SENDING;
        outbox.update(sending);
        List<String> sent = new ArrayList<>();
        sync.drain(new OutboundSync.Transport() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                sent.add(call.request().url().encodedPath());
                if (sent.size() == 1) {
                    assertEquals(creation.operationId, call.request().header("Idempotency-Key"));
                } else {
                    assertEquals("1", call.request().header("X-Base-Revision"));
                }
                var receipt = new com.google.gson.JsonObject();
                receipt.addProperty("id", 411);
                receipt.addProperty("revision", sent.size());
                return (retrofit2.Response<T>) retrofit2.Response.success(receipt,
                        okhttp3.Headers.of("Idempotency-Replayed", sent.size() == 1 ? "true" : "false"));
            }
        });
        assertEquals(List.of("/api/locations", "/api/locations/411"), sent);
        assertEquals(Integer.valueOf(411), outbox.remoteId(8512, "locations", local));
    }

    @Test
    public void aRateLimitedBatchKeepsItsKeysAndResumesWithoutLosingPendingRentals() throws Exception {
        refresh(this::fixture);
        List<Integer> reminderUpdates = new ArrayList<>();
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, reminderUpdates::add);
        var start = java.time.Instant.parse("2026-12-17T10:00:00Z");
        for (int i = 0; i < 12; ++i) {
            var date = start.plusSeconds(i * 86_400L);
            boolean saved = queue(done -> writes.createRental(11,
                    new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                            11, date, date.plusSeconds(3600), "", "", ""), done));
            assertTrue("Fixture rental " + (i + 1) + " failed to queue; active="
                    + sessions.isSessionActive(generation) + ", verificationRequired="
                    + sessions.requiresOnlineVerification(), saved);
        }
        assertEquals(java.util.Collections.nCopies(12, 0), reminderUpdates);
        var dao = database.offlineOperationDao();
        var original = dao.projections(8512);
        assertEquals("All fixture rentals must be queued before the simulated 429", 12, original.size());
        var keys = original.stream().map(op -> op.operationId).collect(java.util.stream.Collectors.toList());
        APIInterface api = new Retrofit.Builder().baseUrl("https://sync.test/api/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        List<String> sent = new ArrayList<>();
        var sync = new OutboundSync(sessions, generation, api, 17);
        try {
            sync.drain(new OutboundSync.Transport() {
                @Override public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                    sent.add(call.request().header("Idempotency-Key"));
                    var response = new okhttp3.Response.Builder().request(call.request())
                            .protocol(Protocol.HTTP_1_1).code(429).message("Fixture")
                            .header("Retry-After", "1").build();
                    return retrofit2.Response.error(ResponseBody.create("{}", MediaType.get("application/json")), response);
                }
            });
            fail("The remaining batch must stop on the first 429");
        } catch (com.ShinKaruma.conciergerie.network.RateLimitedException limited) {
            assertEquals(List.of(keys.get(0)), sent);
            var held = dao.projections(8512);
            assertEquals("RETRY", held.get(0).state);
            assertEquals("PENDING", held.get(1).state);
            assertEquals(limited.retryAtMillis(), held.get(0).retryAt);
            assertTrue(sessions.hasLocalSession());
            Thread.sleep(Math.max(0, limited.retryAtMillis() - System.currentTimeMillis()) + 15);
        }
        sent.clear();
        sync.drain(new OutboundSync.Transport() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                sent.add(call.request().header("Idempotency-Key"));
                var receipt = new com.google.gson.JsonObject();
                receipt.addProperty("id", 411 + sent.size());
                receipt.addProperty("revision", 1);
                return (retrofit2.Response<T>) retrofit2.Response.success(receipt,
                        okhttp3.Headers.of("Idempotency-Replayed", "false"));
            }
        });
        assertEquals(keys, sent);
        assertTrue(dao.projections(8512).stream().allMatch(op -> "CONFIRMED".equals(op.state)));
    }

    @Test
    public void aFailedProjectionRollsBackItsQueueEntryAndAnExpiredSessionCannotWrite() throws Exception {
        refresh(this::fixture);
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        var date = java.time.Instant.parse("2026-12-17T10:00:00Z");
        var request = new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                11, date, date.plusSeconds(3600), "", "", "");
        database.scheduleSnapshotDao().save(new com.ShinKaruma.conciergerie.database.ScheduleSnapshot("planning", "{"));
        assertFalse(queue(done -> writes.createRental(11, request, done)));
        assertTrue(database.offlineOperationDao().projections(8512).isEmpty());
        assertEquals(1, database.locationDao().findForAppartement(
                database.appartementDao().findByServerId(8512, 11).id).size());

        refresh(this::fixture);
        var anchor = SessionManager.class.getDeclaredField("offlineAnchor");
        anchor.setAccessible(true);
        anchor.set(sessions, null);
        assertTrue(sessions.requiresOnlineVerification());
        assertFalse(queue(done -> writes.createRental(11, request, done)));
        assertTrue(database.offlineOperationDao().projections(8512).isEmpty());
    }

    @Test
    public void deletingAnUnsentRentalCancelsItsCreationAndEdits() throws Exception {
        refresh(this::fixture);
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        var date = java.time.Instant.parse("2026-12-17T10:00:00Z");
        assertTrue(queue(done -> writes.createRental(11, new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                11, date, date.plusSeconds(3600), "", "", ""), done)));
        int local = database.offlineOperationDao().projections(8512).get(0).localId;
        assertTrue(queue(done -> writes.editRental(local,
                new com.ShinKaruma.conciergerie.adders.LocationDates(date, date.plusSeconds(7200)), done)));
        assertTrue(queue(done -> writes.deleteRental(local, done)));
        assertTrue(database.offlineOperationDao().projections(8512).isEmpty());
        assertTrue(database.offlineOperationDao().ready(8512, 17, Long.MAX_VALUE).isEmpty());
        assertNull(database.scheduleSnapshotDao().find("location/" + local));
        assertEquals("[]", snapshot("calendar"));
    }

    @Test
    public void correctsAnOverlappingCreationWithoutLosingItsTenantOrDependentService() throws Exception {
        refresh(this::fixture);
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        var original = java.time.Instant.parse("2026-12-17T10:00:00Z");
        assertTrue(queue(done -> writes.createRental(11, new com.ShinKaruma.conciergerie.adders.LocationCreateRequest(
                11, original, original.plusSeconds(3600), "Fictif", "Camille", ""), done)));
        var queue = database.offlineOperationDao();
        var creation = queue.projections(8512).get(0);
        var catalog = new com.google.gson.Gson().fromJson("{\"id\":1,\"nom\":\"Linge\",\"actif\":true,\"typeTarification\":\"UNITE\"}",
                com.ShinKaruma.conciergerie.pojo.CatalogService.class);
        assertTrue(queue(done -> writes.assignService(creation.localId, catalog, 1, done)));
        creation.state = com.ShinKaruma.conciergerie.database.OfflineOperation.CONFLICT;
        creation.failure = "rental_overlap";
        creation.attempts = 1;
        queue.update(creation);
        var corrected = original.plusSeconds(7200);
        assertTrue(queue(done -> writes.correctOverlappingCreation(creation.sequence,
                new com.ShinKaruma.conciergerie.adders.LocationDates(corrected, corrected.plusSeconds(3600)), done)));

        var entries = queue.projections(8512);
        assertEquals(2, entries.size());
        assertEquals(creation.sequence, entries.get(0).sequence);
        assertNotEquals(creation.operationId, entries.get(0).operationId);
        assertTrue(entries.get(0).payload.contains("Fictif"));
        assertTrue(entries.get(0).payload.contains("12:00:00Z"));
        assertEquals(Long.valueOf(creation.sequence), entries.get(1).parentOperation);
        assertTrue(snapshot("location/" + creation.localId).contains("Linge"));
        refresh(this::fixture);
        assertTrue(snapshot("location/" + creation.localId).contains("Linge"));
        assertTrue(snapshot("location/" + creation.localId).contains("12:00:00Z"));
    }

    @Test
    public void queuedRemovalSurvivesFreshServerSnapshot() throws Exception {
        refresh(this::fixture);
        OfflineWrites writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        assertTrue(queue(done -> writes.deleteRental(101, done)));
        assertNull(database.scheduleSnapshotDao().find("location/101"));
        refresh(this::fixture);
        assertNull(database.scheduleSnapshotDao().find("location/101"));
        assertTrue(database.locationDao().findForAppartement(
                database.appartementDao().findByServerId(8512, 11).id).isEmpty());
        var delete = database.offlineOperationDao().projections(8512).get(0);
        assertEquals(1, delete.baseRevision);
        assertEquals("DELETE", delete.action);
    }

    @Test
    public void correctsAnOfflineOwnerConflictAndSendsItsApartmentWithTheRemoteOwner() throws Exception {
        var writes = new OfflineWrites(sessions, generation, () -> {}, id -> {});
        var draft = new com.ShinKaruma.conciergerie.pojo.OwnerDraft("Exemple", "Camille", "draft@example.test", "");
        var local = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(queue(done -> writes.saveOwner(draft, id -> {
            if (id != null) local.set(id);
            done.accept(id != null);
        })));
        assertTrue(local.get() < 0);
        assertTrue(snapshot("property_owners").contains("draft@example.test"));

        var owner = draft.toOwner(local.get());
        var apartment = new com.ShinKaruma.conciergerie.adders.AppartementCreateDTO(
                owner, "Fictif", "Rue de test", "3", "", "", 0);
        assertTrue(queue(done -> writes.saveApartment(0, apartment, owner, done)));
        var dao = database.offlineOperationDao();
        var original = dao.projections(8512).get(0);
        var child = dao.projections(8512).get(1);
        assertEquals(Long.valueOf(original.sequence), child.parentOperation);

        List<String> sent = new ArrayList<>();
        APIInterface api = new Retrofit.Builder().baseUrl("https://sync.test/api/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        var sync = new OutboundSync(sessions, generation, api, 17);
        sync.drain(new OutboundSync.Transport() {
            @Override public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                sent.add(call.request().url().encodedPath());
                assertEquals(original.operationId, call.request().header("Idempotency-Key"));
                return retrofit2.Response.error(409,
                        ResponseBody.create("{\"code\":\"owner_email_unavailable\"}", MediaType.get("application/json")));
            }
        });
        assertEquals(List.of("/api/proprietaires"), sent);
        assertEquals("owner_email_unavailable", dao.find(8512, original.sequence).failure);

        var correction = new com.ShinKaruma.conciergerie.pojo.OwnerDraft("Exemple", "Camille", "corrected@example.test", "");
        assertTrue(queue(done -> writes.correctOwnerCreation(original.sequence, correction, done)));
        var replacement = dao.latest(8512, OfflineWrites.OWNER, local.get());
        assertNotEquals(original.operationId, replacement.operationId);
        assertEquals(Long.valueOf(replacement.sequence), dao.find(8512, child.sequence).parentOperation);
        assertTrue(snapshot("property_owners").contains("corrected@example.test"));

        sent.clear();
        sync.drain(new OutboundSync.Transport() {
            @Override @SuppressWarnings("unchecked")
            public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) throws IOException {
                String path = call.request().url().encodedPath();
                sent.add(path);
                assertNotNull(call.request().body());
                var buffer = new okio.Buffer();
                call.request().body().writeTo(buffer);
                String payload = buffer.readUtf8();
                var receipt = new com.google.gson.JsonObject();
                if (path.endsWith("proprietaires")) {
                    assertEquals(replacement.operationId, call.request().header("Idempotency-Key"));
                    assertTrue(payload.contains("corrected@example.test"));
                    receipt.addProperty("id", 321);
                } else {
                    assertTrue(payload.contains("/api/proprietaires/321"));
                    receipt.addProperty("id", 456);
                }
                receipt.addProperty("revision", 1);
                return (retrofit2.Response<T>) retrofit2.Response.success(receipt,
                        okhttp3.Headers.of("Idempotency-Replayed", "false"));
            }
        });
        assertEquals(List.of("/api/proprietaires", "/api/appartements"), sent);
        assertEquals(Integer.valueOf(321), dao.remoteId(8512, OfflineWrites.OWNER, local.get()));
        assertEquals("CONFIRMED", dao.find(8512, child.sequence).state);
    }

    @Test
    public void directoryCacheSurvivesOfflineAndInvalidatesAcrossSessionsAndPermissions() throws Exception {
        var agency = new com.ShinKaruma.conciergerie.pojo.Conciergerie();
        agency.setId(17);
        assertTrue(sessions.setCurrentUser(generation,
                new User(8512, "staff@example.test", null, "Fictif", "Test", "CONCIERGE", "", agency)));
        var directoryAccount = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Account(8512, "Fictif", "Test", "CONCIERGE", false);
        var profile = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency(17, "Test agency", null, null, directoryAccount);
        var publicContact = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact(
                1, "Concierge", "Fictif", "office@example.test", null, "ACTIVE", null, false);
        var page = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Page(List.of(publicContact), List.of(), false);
        var api = new Retrofit.Builder().baseUrl("https://sync.test/api/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        var directory = new DirectoryRepository(sessions, generation, api);
        directory.refresh(new OutboundSync.Transport() {
            @Override @SuppressWarnings("unchecked")
            public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                Object fixture = call.request().url().encodedPath().endsWith("/contacts") ? page : profile;
                return (retrofit2.Response<T>) retrofit2.Response.success(fixture);
            }
        });
        assertTrue(snapshot(DirectoryRepository.CACHE_KEY).contains("office@example.test"));
        try {
            directory.refresh(new OutboundSync.Transport() {
                @Override public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) throws IOException {
                    throw new IOException("Offline fixture");
                }
            });
            fail("Offline refresh cannot replace a directory snapshot");
        } catch (IOException expected) {
            assertNotNull(observeOnce(directory.observe()));
        }

        assertTrue(sessions.setCurrentUser(generation,
                new User(8512, "staff@example.test", null, "Fictif", "Test", "PROPRIETAIRE", "", agency)));
        assertNull(observeOnce(directory.observe()));
        var business = new BusinessSyncRepository(sessions, generation, api);
        business.saveAccountScope(17, true);
        business.saveAccountScope(17, false);
        assertNull(database.scheduleSnapshotDao().find(DirectoryRepository.CACHE_KEY));

        var oldScope = sessions.getDirectoryScope(generation);
        sessions.clear();
        long other = signIn(8513);
        assertNull(new DirectoryRepository(sessions, other, api).observe().getValue());
        assertNull(sessions.getDatabase(other).scheduleSnapshotDao().find(DirectoryRepository.CACHE_KEY));
        generation = signIn(8512);
        assertNotEquals(oldScope, sessions.getDirectoryScope(generation));
    }

    @Test
    public void openDirectoryDropsWithdrawnContactsAndClearsRevokedSnapshotBeforePaging() throws Exception {
        var agency = new com.ShinKaruma.conciergerie.pojo.Conciergerie();
        agency.setId(17);
        assertTrue(sessions.setCurrentUser(generation,
                new User(8512, "staff@example.test", null, "Fictif", "Test", "CONCIERGE", "", agency)));
        var authorized = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Account(8512, "Fictif", "Test", "CONCIERGE", true);
        var revoked = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Account(8512, "Fictif", "Test", "CONCIERGE", false);
        var publishedProfile = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency(17, "Test agency", null, null, authorized);
        var revokedProfile = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency(17, "Test agency", null, null, revoked);
        var published = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact(
                1, "Concierge", "Fictif", "office@example.test", "0102030405", "ACTIVE", null, false);
        var withdrawn = new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact(
                1, "Concierge", "Fictif", null, null, "ACTIVE", null, false);
        var api = new Retrofit.Builder().baseUrl("https://sync.test/api/")
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        var directory = new DirectoryRepository(sessions, generation, api);
        var live = directory.observe();
        var events = new java.util.concurrent.LinkedBlockingQueue<java.util.Optional<com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Snapshot>>();
        androidx.lifecycle.Observer<com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Snapshot> observer =
                value -> events.add(java.util.Optional.ofNullable(value));
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> live.observeForever(observer));
        try {
            assertEquals(java.util.Optional.empty(), events.poll(10, TimeUnit.SECONDS));
            directory.refresh(directoryFixture(publishedProfile, published));
            var first = events.poll(10, TimeUnit.SECONDS).orElseThrow();
            assertEquals("office@example.test", first.concierges().get(0).email());

            directory.refresh(directoryFixture(publishedProfile, withdrawn));
            var afterWithdrawal = events.poll(10, TimeUnit.SECONDS).orElseThrow();
            assertNull(afterWithdrawal.concierges().get(0).email());
            assertNull(afterWithdrawal.concierges().get(0).telephone());
            assertFalse(snapshot(DirectoryRepository.CACHE_KEY).contains("office@example.test"));

            try {
                directory.refresh(new OutboundSync.Transport() {
                    @Override @SuppressWarnings("unchecked")
                    public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) throws IOException {
                        if (call.request().url().encodedPath().endsWith("/contacts")) {
                            assertNull(database.scheduleSnapshotDao().find(DirectoryRepository.CACHE_KEY));
                            throw new IOException("Fixture page interrupted after metadata revocation");
                        }
                        return (retrofit2.Response<T>) retrofit2.Response.success(revokedProfile);
                    }
                });
                fail("The interrupted page must throw");
            } catch (IOException expected) {
                assertEquals(java.util.Optional.empty(), events.poll(10, TimeUnit.SECONDS));
            }

            directory.refresh(directoryFixture(revokedProfile, withdrawn));
            assertFalse(events.poll(10, TimeUnit.SECONDS).orElseThrow().agency().compte().peutInviter());
            var roleChanged = new User(8512, "staff@example.test", null, "Fictif", "Test", "PROPRIETAIRE", "", agency);
            assertTrue(sessions.setCurrentUser(generation, roleChanged));
            var business = new BusinessSyncRepository(sessions, generation, api);
            business.saveAccountScope(17, true);
            business.saveAccountScope(17, false);
            assertEquals(java.util.Optional.empty(), events.poll(10, TimeUnit.SECONDS));
        } finally {
            instrumentation.runOnMainSync(() -> live.removeObserver(observer));
        }
    }

    private static OutboundSync.Transport directoryFixture(com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency agency,
            com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Contact contact) {
        return new OutboundSync.Transport() {
            @Override @SuppressWarnings("unchecked")
            public <T> retrofit2.Response<T> exchange(retrofit2.Call<T> call) {
                Object fixture = call.request().url().encodedPath().endsWith("/contacts")
                        ? new com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Page(List.of(contact), List.of(), false) : agency;
                return (retrofit2.Response<T>) retrofit2.Response.success(fixture);
            }
        };
    }

    private static <T> T observeOnce(androidx.lifecycle.LiveData<T> data) throws InterruptedException {
        var result = new java.util.concurrent.atomic.AtomicReference<T>();
        var loaded = new java.util.concurrent.CountDownLatch(1);
        androidx.lifecycle.Observer<T> observer = value -> {
            result.set(value);
            loaded.countDown();
        };
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> data.observeForever(observer));
        try {
            assertTrue(loaded.await(10, TimeUnit.SECONDS));
            return result.get();
        } finally {
            instrumentation.runOnMainSync(() -> data.removeObserver(observer));
        }
    }

    private static boolean queue(java.util.function.Consumer<java.util.function.Consumer<Boolean>> action)
            throws InterruptedException {
        var complete = new java.util.concurrent.CountDownLatch(1);
        var result = new java.util.concurrent.atomic.AtomicBoolean();
        action.accept(saved -> {
            result.set(saved);
            complete.countDown();
        });
        assertTrue(complete.await(10, TimeUnit.SECONDS));
        return result.get();
    }
    private long signIn(int id) {
        long current = sessions.beginLogin();
        assertTrue(sessions.completeLogin(current, new TokenPair("fixture", "fixture")));
        assertTrue(sessions.setCurrentUser(current,
                new User(id, "fixture@example.test", null, "Test", "Compte", "CONCIERGE", "000", null)));
        return current;
    }

    private String snapshot(String name) {
        return database.scheduleSnapshotDao().find(name).payload;
    }

    private void refresh(Function<HttpUrl, String> respond) throws IOException {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            String body = respond.apply(chain.request().url());
            return new okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(body == null ? 503 : 200).message("Fixture")
                    .body(ResponseBody.create(body == null ? "{}" : body, MediaType.get("application/json")))
                    .build();
        }).build();
        APIInterface api = new Retrofit.Builder().baseUrl("https://sync.test/api/").client(client)
                .addConverterFactory(GsonConverterFactory.create()).build().create(APIInterface.class);
        new BusinessSyncRepository(sessions, generation, api).refresh(BusinessSyncRepository::requireSuccess);
    }

    private void expectFailure(Function<HttpUrl, String> respond) throws IOException {
        try {
            refresh(respond);
            fail("Incomplete sync must fail");
        } catch (IOException expected) {
            // Previous cache stays available.
        }
    }

    private String fixture(HttpUrl url) {
        String page = url.queryParameter("page");
        return switch (url.encodedPath()) {
            case "/api/appartements" -> "1".equals(page) ? "[{\"id\":11,\"nom\":\"Test A\"}]"
                    : "2".equals(page) ? "[{\"id\":12,\"nom\":\"Test B\"}]" : "[]";
            case "/api/appartements/11" -> "{\"id\":11,\"nom\":\"Test A\",\"locations\":[{\"id\":101," + LOCATION_DATES + "}]}";
            case "/api/appartements/12" -> "{\"id\":12,\"nom\":\"Test B\",\"locations\":[]}";
            case "/api/locations/101" -> "{\"id\":101,\"revision\":1," + LOCATION_DATES
                    + ",\"appartement\":{\"id\":11,\"nom\":\"Test A\"},\"locataire\":{\"nom\":\"Fictif\",\"prenom\":\"Test\"},"
                    + "\"services\":[{\"id\":1,\"nomServiceApplique\":\"Linge\",\"quantite\":1,\"statut\":\"PREVUE\"}]}";
            case "/api/proprietaires" -> "1".equals(page) ? "[{\"id\":123}]" : "2".equals(page) ? "[{\"id\":124}]" : "[]";
            case "/api/services" -> "1".equals(page) ? "[{\"id\":1,\"nom\":\"Linge\",\"actif\":true}]"
                    : "2".equals(page) ? "[{\"id\":2,\"nom\":\"Menage\",\"actif\":true}]" : "[]";
            case "/api/planning", "/api/calendar" -> "[]";
            default -> throw new AssertionError("Unexpected path " + url.encodedPath());
        };
    }
}
