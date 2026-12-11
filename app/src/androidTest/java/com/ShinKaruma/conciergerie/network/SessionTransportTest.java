package com.ShinKaruma.conciergerie.network;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.pojo.User;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.ResponseBody;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SessionTransportTest {
    private static final String EXPIRED = "header.eyJleHAiOjF9.signature";
    private static final Request REQUEST = new Request.Builder()
            .url("https://session.test/api/me").build();
    private SessionManager sessions;
    private long generation;

    @Before
    public void login() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        sessions = SessionManager.getInstance(context);
        generation = sessions.beginLogin();
        assertTrue(sessions.completeLogin(generation, new TokenPair(EXPIRED, "previous-refresh")));
        assertTrue(sessions.setCurrentUser(generation,
                new User(42, "fixture@example.test", null, "Test", "Compte", "CONCIERGE", "000", null)));
    }

    @After
    public void clear() {
        sessions.clear();
    }

    @Test
    public void offlineThenOnlineRenewsWithoutLosingTheLocalSession() throws IOException {
        AtomicInteger refreshes = new AtomicInteger();
        OkHttpClient client = client(chain -> {
            if (refreshes.getAndIncrement() == 0) throw new IOException("Synthetic network outage");
            return response(chain, 200, "{\"token\":\"new-access\",\"refreshToken\":\"new-refresh\"}");
        }, chain -> {
            assertEquals("Bearer new-access", chain.request().header("Authorization"));
            return response(chain, 200, "{}");
        });
        expectIOException(client);
        assertTrue(sessions.hasLocalSession());
        assertEquals(EXPIRED, sessions.getAccessToken());
        try (okhttp3.Response result = client.newCall(REQUEST).execute()) {
            assertEquals(200, result.code());
        }
        assertEquals(2, refreshes.get());
        assertEquals(generation, sessions.getSessionGeneration());
        assertEquals("new-refresh", sessions.getRefreshToken());
    }

    @Test
    public void temporaryServerFailurePreservesLocalSession() throws IOException {
        expectIOException(client(chain -> response(chain, 503, "{}"), this::unexpectedRequest));
        assertTrue(sessions.hasLocalSession());
    }

    @Test
    public void definitiveRefreshRefusalRevokesOnlyTheActiveSession() throws IOException {
        expectIOException(client(chain -> response(chain, 401, "{}"), this::unexpectedRequest));
        assertFalse(sessions.hasLocalSession());
        assertFalse(sessions.isGenerationCurrent(generation));
    }

    @Test
    public void previousSessionResponseCannotRevokeNewLogin() throws IOException {
        OkHttpClient client = client(chain -> {
            long next = sessions.beginLogin();
            assertTrue(sessions.completeLogin(next, new TokenPair("other-access", "other-refresh")));
            assertTrue(sessions.setCurrentUser(next,
                    new User(51, "other@example.test", null, "Test", "Autre", "CONCIERGE", "000", null)));
            return response(chain, 401, "{}");
        }, this::unexpectedRequest);
        expectIOException(client);
        assertEquals(Integer.valueOf(51), sessions.getCurrentUserId());
        assertEquals("other-refresh", sessions.getRefreshToken());
    }

    @Test
    public void queuedRequestFromOldClientNeverUsesTheNewAccountTokens() throws IOException {
        OkHttpClient previous = client(this::unexpectedRequest, this::unexpectedRequest);
        long next = sessions.beginLogin();
        assertTrue(sessions.completeLogin(next, new TokenPair("other-access", "other-refresh")));
        assertTrue(sessions.setCurrentUser(next,
                new User(51, "other@example.test", null, "Test", "Autre", "CONCIERGE", "000", null)));

        expectIOException(previous);
        assertEquals(Integer.valueOf(51), sessions.getCurrentUserId());
    }

    @Test
    public void businessLimitDoesNotRefreshOrRevokeAndThenResumes() throws Exception {
        String valid = "header.eyJleHAiOjQxMDI0NDQ4MDB9.signature";
        assertTrue(sessions.replaceTokens(sessions.snapshot(), new TokenPair(valid, "previous-refresh")));
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = client(this::unexpectedRequest, chain -> {
            if (requests.getAndIncrement() == 0) {
                return response(chain, 429, "{}").newBuilder().header("Retry-After", "1").build();
            }
            return response(chain, 200, "{}");
        });
        long deadline = expectRateLimit(client);
        assertEquals(deadline, expectRateLimit(client));
        assertEquals(1, requests.get());
        assertTrue(sessions.hasLocalSession());
        assertEquals(valid, sessions.getAccessToken());
        Thread.sleep(Math.max(0, deadline - System.currentTimeMillis()) + 15);
        try (okhttp3.Response resumed = client.newCall(REQUEST).execute()) {
            assertEquals(200, resumed.code());
        }
        assertEquals(2, requests.get());
    }

    @Test
    public void limitedRefreshKeepsTheSessionAndSuppressesAnotherAttempt() throws Exception {
        AtomicInteger refreshes = new AtomicInteger();
        OkHttpClient client = client(chain -> {
            refreshes.incrementAndGet();
            return response(chain, 429, "{}").newBuilder().header("Retry-After", "3").build();
        }, this::unexpectedRequest);
        long deadline = expectRateLimit(client);
        assertEquals(deadline, expectRateLimit(client));
        assertEquals(1, refreshes.get());
        assertTrue(sessions.hasLocalSession());
        assertEquals("previous-refresh", sessions.getRefreshToken());
    }

    private static long expectRateLimit(OkHttpClient client) throws IOException {
        try (okhttp3.Response ignored = client.newCall(REQUEST).execute()) {
            fail("Expected the rate limit");
            return 0;
        } catch (RateLimitedException error) {
            return error.retryAtMillis();
        }
    }

    private OkHttpClient client(Interceptor refresh, Interceptor api) {
        AuthApi auth = new Retrofit.Builder().baseUrl("https://session.test/api/")
                .client(new OkHttpClient.Builder().addInterceptor(refresh).build())
                .addConverterFactory(GsonConverterFactory.create()).build().create(AuthApi.class);
        return new OkHttpClient.Builder()
                .addInterceptor(new AuthInterceptor(sessions, new TokenRefreshService(auth)))
                .addInterceptor(api).build();
    }

    private static okhttp3.Response response(Interceptor.Chain chain, int code, String json) {
        return new okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("Fixture").body(ResponseBody.create(json, MediaType.get("application/json")))
                .build();
    }

    private okhttp3.Response unexpectedRequest(Interceptor.Chain chain) {
        throw new AssertionError("A failed refresh must not send the protected request");
    }

    private static void expectIOException(OkHttpClient client) throws IOException {
        try (okhttp3.Response ignored = client.newCall(REQUEST).execute()) {
            fail("Expected the request to be stopped");
        } catch (IOException expected) {
            // Callers can keep serving Room data.
        }
    }
}
