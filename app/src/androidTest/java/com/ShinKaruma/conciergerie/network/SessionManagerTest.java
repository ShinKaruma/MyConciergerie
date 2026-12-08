package com.ShinKaruma.conciergerie.network;

import android.content.Context;
import android.database.Cursor;
import android.util.AtomicFile;
import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.database.AppartementEntity;
import com.ShinKaruma.conciergerie.pojo.User;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SessionManagerTest {

    private Context context;
    private SessionManager session;

    private final List<String> testDatabases = new ArrayList<>();

    @Before
    public void setUp() {
        context = InstrumentationRegistry
                .getInstrumentation()
                .getTargetContext();

        session = SessionManager.getInstance(context);
        session.clear();
    }

    @After
    public void tearDown() throws Exception {
        session.clear();

        for (String databaseName : testDatabases) {
            deleteTestDatabase(databaseName);
        }
    }

    @Test
    public void expiredAccessTokenStillRestoresTheIdentifiedLocalSession() {
        long generation = session.beginLogin();
        assertTrue(session.completeLogin(generation, new TokenPair("header.eyJleHAiOjF9.signature", "refresh")));
        assertTrue(session.setCurrentUser(generation, createUser(42)));

        SessionManager restarted = new SessionManager(context);
        assertTrue(restarted.hasLocalSession());
        assertFalse(restarted.hasValidAccessToken());
        assertEquals(Integer.valueOf(42), restarted.getCurrentUserId());
        assertEquals("refresh", restarted.getRefreshToken());
    }

    @Test
    public void legacyCredentialsAreMigratedAndDoNotReappearAfterLogout() {
        context.getSharedPreferences(SessionVault.LEGACY, Context.MODE_PRIVATE).edit()
                .putString("access_token", "legacy-access")
                .putString("refresh_token", "legacy-refresh")
                .putInt("user_id", 42).commit();

        SessionManager restarted = new SessionManager(context);
        assertTrue(restarted.hasLocalSession());
        assertEquals("legacy-access", restarted.getAccessToken());
        assertTrue(context.getSharedPreferences(SessionVault.LEGACY, Context.MODE_PRIVATE).getAll().isEmpty());
        String sealed = context.getSharedPreferences(SessionVault.SEALED, Context.MODE_PRIVATE)
                .getString("session", "");
        assertFalse(sealed.isEmpty());
        assertFalse(sealed.contains("legacy-refresh"));
        restarted.clear();
        assertFalse(new SessionManager(context).hasLocalSession());
    }

    @Test
    public void tamperedCredentialStorageFailsClosed() {
        loginAs(42);
        context.getSharedPreferences(SessionVault.SEALED, Context.MODE_PRIVATE).edit()
                .putString("session", "corrupted").commit();
        assertFalse(new SessionManager(context).hasLocalSession());
    }

    @Test
    public void serverRejectionOnlyClearsTheMatchingSession() {
        loginAs(42);
        SessionManager.Snapshot obsolete = session.snapshot();
        loginAs(51);

        assertFalse(session.revokeIfCurrent(obsolete));
        assertEquals(Integer.valueOf(51), session.getCurrentUserId());
        assertTrue(session.revokeIfCurrent(session.snapshot()));
        assertFalse(new SessionManager(context).hasLocalSession());
    }

    @Test
    public void offlineExpirySurvivesRestartAndOnlineVerificationKeepsTheSameDatabase() {
        long generation = loginAs(42);
        AppDatabase database = session.getDatabase(generation);
        new SessionVault(context).save(new SessionVault.State(
                new TokenPair(session.getAccessToken(), session.getRefreshToken()), 42,
                new OfflineAccess.Anchor(System.currentTimeMillis() - OfflineAccess.LIMIT - 100, 0, -1), 23));
        SessionManager restarted = new SessionManager(context);
        long restoredGeneration = restarted.getSessionGeneration();

        assertTrue(restarted.hasLocalSession());
        assertTrue(restarted.requiresOnlineVerification());
        assertEquals(0, restarted.takeOfflineWarningMinutes());
        assertSame(database, restarted.getDatabase(restoredGeneration));
        assertTrue(restarted.setCurrentUser(restoredGeneration, createUser(42)));
        assertFalse(restarted.requiresOnlineVerification());
        assertFalse(new SessionManager(context).requiresOnlineVerification());
        assertSame(database, restarted.getDatabase(restoredGeneration));
    }

    @Test
    public void offlineReminderIsRememberedAcrossRestart() {
        loginAs(42);
        new SessionVault(context).save(new SessionVault.State(
                new TokenPair(session.getAccessToken(), session.getRefreshToken()), 42,
                new OfflineAccess.Anchor(System.currentTimeMillis() - 13 * OfflineAccess.HOUR, 0, -1), 0));

        SessionManager restarted = new SessionManager(context);
        assertEquals(11 * 60, restarted.takeOfflineWarningMinutes());
        assertEquals(0, restarted.takeOfflineWarningMinutes());
        assertEquals(0, new SessionManager(context).takeOfflineWarningMinutes());
    }

    // SESSION LIFECYCLE

    @Test
    public void databaseAccessWithoutSessionIsRejected() {
        assertDatabaseAccessRejected(
                session.getSessionGeneration()
        );
    }

    @Test
    public void loginCreatesNewGeneration() {
        long previous = session.getSessionGeneration();
        long current = session.beginLogin();

        assertTrue(current > previous);
        assertFalse(session.isGenerationCurrent(previous));
        assertTrue(session.isGenerationCurrent(current));
    }

    @Test
    public void secondLoginInvalidatesFirstAttempt() {
        long first = session.beginLogin();
        long second = session.beginLogin();

        assertNotEquals(first, second);
        assertFalse(session.isGenerationCurrent(first));
        assertTrue(session.isGenerationCurrent(second));
    }

    @Test
    public void obsoleteLoginCancellationDoesNotAffectNewAttempt() {
        long first = session.beginLogin();
        long second = session.beginLogin();

        session.cancelLogin(first);

        assertTrue(session.isGenerationCurrent(second));
    }

    @Test
    public void cancellingCurrentLoginInvalidatesGeneration() {
        long generation = session.beginLogin();

        session.cancelLogin(generation);

        assertFalse(session.isGenerationCurrent(generation));
        assertNull(session.getCurrentUser());
        assertNull(session.getAccessToken());
        assertNull(session.getRefreshToken());
    }

    @Test
    public void logoutInvalidatesGeneration() {
        long generation = loginAs(42);

        session.clear();

        assertFalse(session.isGenerationCurrent(generation));
        assertFalse(session.isSessionActive(generation));

        assertNull(session.getCurrentUser());
        assertNull(session.getCurrentUserId());
        assertNull(session.getAccessToken());
        assertNull(session.getRefreshToken());
    }

    // AUTHENTICATION

    @Test
    public void successfulLoginStoresBothTokens() {
        long generation = session.beginLogin();

        assertTrue(session.completeLogin(
                generation,
                new TokenPair("access-a", "refresh-a")
        ));

        assertEquals("access-a", session.getAccessToken());
        assertEquals("refresh-a", session.getRefreshToken());
    }

    @Test
    public void incompleteTokenPairIsRejected() {
        long generation = session.beginLogin();

        assertFalse(session.completeLogin(
                generation,
                new TokenPair("access-a", null)
        ));

        assertNull(session.getAccessToken());
        assertNull(session.getRefreshToken());
    }

    @Test
    public void obsoleteLoginResponseIsRejected() {
        long oldGeneration = session.beginLogin();
        long newGeneration = session.beginLogin();

        assertTrue(session.completeLogin(
                newGeneration,
                new TokenPair("access-b", "refresh-b")
        ));

        assertFalse(session.completeLogin(
                oldGeneration,
                new TokenPair("access-a", "refresh-a")
        ));

        assertEquals("access-b", session.getAccessToken());
        assertEquals("refresh-b", session.getRefreshToken());
    }

    @Test
    public void sessionRequiresUserIdentity() {
        long generation = session.beginLogin();

        assertTrue(session.completeLogin(
                generation,
                new TokenPair("access-a", "refresh-a")
        ));

        assertFalse(session.isSessionActive(generation));
        assertDatabaseAccessRejected(generation);

        assertTrue(session.setCurrentUser(
                generation, createUser(42)
        ));

        assertTrue(session.isSessionActive(generation));
        assertEquals(
                Integer.valueOf(42),
                session.getCurrentUserId()
        );
    }

    @Test
    public void obsoleteUserResponseIsRejected() {
        long oldGeneration = loginAs(42);
        long newGeneration = loginAs(51);

        assertFalse(session.setCurrentUser(
                oldGeneration,
                createUser(42)
        ));

        assertTrue(session.isSessionActive(newGeneration));
        assertEquals(
                Integer.valueOf(51),
                session.getCurrentUserId()
        );
    }

    @Test
    public void unexpectedIdentityChangeInvalidatesSession() {
        long generation = loginAs(42);

        assertFalse(session.setCurrentUser(
                generation,
                createUser(51)
        ));

        assertFalse(session.isSessionActive(generation));
        assertNull(session.getCurrentUser());
        assertNull(session.getAccessToken());
        assertNull(session.getRefreshToken());
    }

    // TOKEN REFRESH

    @Test
    public void refreshPreservesSessionGeneration() {
        long generation = loginAs(42);

        assertTrue(session.replaceTokens(
                session.snapshot(),
                new TokenPair("new-access", "new-refresh")
        ));

        assertEquals(generation, session.getSessionGeneration());
        assertEquals("new-access", session.getAccessToken());
        assertEquals("new-refresh", session.getRefreshToken());
        assertTrue(session.isSessionActive(generation));
    }

    @Test
    public void refreshFromPreviousSessionIsRejected() {
        loginAs(42);

        SessionManager.Snapshot obsoleteSnapshot =
                session.snapshot();

        loginAs(51);

        assertFalse(session.replaceTokens(
                obsoleteSnapshot,
                new TokenPair("old-access", "old-refresh")
        ));

        assertEquals("access-51", session.getAccessToken());
        assertEquals("refresh-51", session.getRefreshToken());
    }

    @Test
    public void concurrentOutdatedRefreshIsRejected() {
        loginAs(42);

        SessionManager.Snapshot snapshot = session.snapshot();

        assertTrue(session.replaceTokens(
                snapshot,
                new TokenPair("fresh-access", "fresh-refresh")
        ));

        assertFalse(session.replaceTokens(
                snapshot,
                new TokenPair("obsolete-access", "obsolete-refresh")
        ));

        assertEquals("fresh-access", session.getAccessToken());
        assertEquals("fresh-refresh", session.getRefreshToken());
    }

    @Test
    public void refreshWithoutExistingTokensIsRejected() {
        assertFalse(session.replaceTokens(
                session.snapshot(),
                new TokenPair("access-a", "refresh-a")
        ));

        assertNull(session.getAccessToken());
        assertNull(session.getRefreshToken());
    }

    // DATABASE ISOLATION

    @Test
    public void logoutClosesDatabase() throws Exception {
        int userId = allocateTestUserId();
        long generation = loginAs(userId);

        AppDatabase database = session.getDatabase(generation);

        database.getOpenHelper().getWritableDatabase();

        assertTrue(database.isOpen());

        session.clear();

        assertFalse(database.isOpen());
        assertDatabaseAccessRejected(generation);
    }

    @Test
    public void databaseSurvivesLogoutAndLogin() throws Exception {
        int userId = allocateTestUserId();
        long firstGeneration = loginAs(userId);

        AppDatabase database =
                session.getDatabase(firstGeneration);

        insertAppartement(database, userId);

        assertEquals(1, countAppartements(database));

        session.clear();

        long secondGeneration = loginAs(userId);

        database = session.getDatabase(secondGeneration);

        assertNotEquals(firstGeneration, secondGeneration);
        assertEquals(1, countAppartements(database));
    }

    @Test
    public void accountsHaveIsolatedDatabases() throws Exception {
        int userA = allocateTestUserId();
        int userB = allocateTestUserId();

        long generationA = loginAs(userA);

        AppDatabase databaseA =
                session.getDatabase(generationA);

        insertAppartement(databaseA, userA);

        assertEquals(1, countAppartements(databaseA));

        long generationB = loginAs(userB);

        assertDatabaseAccessRejected(generationA);

        AppDatabase databaseB =
                session.getDatabase(generationB);

        assertNotSame(databaseA, databaseB);
        assertFalse(databaseA.isOpen());
        assertEquals(0, countAppartements(databaseB));

        long newGenerationA = loginAs(userA);

        assertEquals(
                1,
                countAppartements(
                        session.getDatabase(newGenerationA)
                )
        );
    }

    // HELPERS

    private long loginAs(int userId) {
        long generation = session.beginLogin();

        assertTrue(session.completeLogin(
                generation,
                new TokenPair(
                        "access-" + userId,
                        "refresh-" + userId
                )
        ));

        assertTrue(session.setCurrentUser(
                generation,
                createUser(userId)
        ));

        return generation;
    }

    private User createUser(int id) {
        return new User(
                id,
                "test@example.invalid",
                null,
                "Test",
                "Utilisateur",
                "CONCIERGE",
                null,
                null
        );
    }

    private void assertDatabaseAccessRejected(long generation) {
        try {
            session.getDatabase(generation);

            fail("Database access should have been rejected");

        } catch (IllegalStateException expected) {
            // Expected behavior.
        }
    }

    private void insertAppartement(
            AppDatabase database,
            int userId
    ) {
        AppartementEntity appartement = new AppartementEntity();

        appartement.serverId = 100;
        appartement.userId = userId;
        appartement.name = "Appartement de test";

        database.appartementDao().insert(appartement);
    }

    private int countAppartements(AppDatabase database) {
        try (Cursor cursor = database.getOpenHelper()
                .getReadableDatabase()
                .query("SELECT COUNT(*) FROM appartements")) {

            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }

    private int allocateTestUserId() throws Exception {
        SecureRandom random = new SecureRandom();

        KeyStore keyStore = KeyStore.getInstance(
                "AndroidKeyStore"
        );

        keyStore.load(null);

        while (true) {
            int id = 1_000_000_000
                    + random.nextInt(1_000_000_000);

            String dbName = "myconciergerie_user_" + id + ".db";

            String identifier = getIdentifier(dbName);

            if (!testDatabases.contains(dbName)
                    && !context.getDatabasePath(dbName).exists()
                    && !getKeyFile(identifier).exists()
                    && !new File(
                    getKeyFile(identifier).getPath() + ".bak"
            ).exists()
                    && !new File(
                    getKeyFile(identifier).getPath() + ".new"
            ).exists()
                    && !keyStore.containsAlias(
                    "sqlcipher_aes_gcm_v1_" + identifier
            )) {

                testDatabases.add(dbName);

                return id;
            }
        }
    }

    private String getIdentifier(String databaseName)
            throws Exception {

        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(databaseName.getBytes(
                        StandardCharsets.UTF_8
                ));

        return Base64.encodeToString(
                hash,
                Base64.URL_SAFE
                        | Base64.NO_WRAP
                        | Base64.NO_PADDING
        );
    }

    private File getKeyFile(String identifier) {
        return new File(
                new File(
                        context.getNoBackupFilesDir(),
                        "sqlcipher_keys"
                ),
                identifier + ".key"
        );
    }

    private void deleteTestDatabase(String databaseName)
            throws Exception {

        context.deleteDatabase(databaseName);

        String identifier = getIdentifier(databaseName);

        new AtomicFile(getKeyFile(identifier)).delete();

        KeyStore keyStore = KeyStore.getInstance(
                "AndroidKeyStore"
        );

        keyStore.load(null);

        keyStore.deleteEntry(
                "sqlcipher_aes_gcm_v1_" + identifier
        );
    }
}