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
            case "/api/locations/101" -> "{\"id\":101," + LOCATION_DATES
                    + ",\"appartement\":{\"nom\":\"Test A\"},\"locataire\":{\"nom\":\"Fictif\",\"prenom\":\"Test\"},"
                    + "\"services\":[{\"id\":1,\"nomServiceApplique\":\"Linge\",\"quantite\":1,\"statut\":\"PREVUE\"}]}";
            case "/api/proprietaires" -> "1".equals(page) ? "[{\"id\":123}]" : "2".equals(page) ? "[{\"id\":124}]" : "[]";
            case "/api/services" -> "1".equals(page) ? "[{\"id\":1,\"nom\":\"Linge\",\"actif\":true}]"
                    : "2".equals(page) ? "[{\"id\":2,\"nom\":\"Menage\",\"actif\":true}]" : "[]";
            case "/api/planning", "/api/calendar" -> "[]";
            default -> throw new AssertionError("Unexpected path " + url.encodedPath());
        };
    }
}
