package com.ShinKaruma.conciergerie.network;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.sync.BusinessSync;
import java.util.Objects;

public class SessionManager {
    private static SessionManager instance;

    private final Context appContext;
    private final SessionVault vault;
    private TokenPair tokens;
    private final MutableLiveData<Long> activeSession;
    private final MutableLiveData<Long> onlineVerification = new MutableLiveData<>();
    private final int bootCount;
    private OfflineAccess.Anchor offlineAnchor;
    private int warningHour;
    private User currentUser;
    private Integer currentUserId;
    private long sessionGeneration;
    private long writeRevision;
    private boolean loginPending;
    private String directoryScope;

    SessionManager(Context context) {
        appContext = context.getApplicationContext();
        vault = new SessionVault(appContext);
        SessionVault.State saved = vault.load();
        tokens = saved.tokens();
        currentUserId = saved.userId();
        bootCount = readBootCount(appContext);
        offlineAnchor = saved.anchor();
        warningHour = saved.warningHour();
        directoryScope = saved.directoryScope() == null ? newDirectoryScope() : saved.directoryScope();
        if (offlineAnchor == null && tokens != null) {
            long issued = JwtUtils.issuedAtMillis(tokens.getAccessToken());
            if (issued > 0) offlineAnchor = new OfflineAccess.Anchor(issued, 0, -1);
        }
        activeSession = new MutableLiveData<>(currentUserId != null ? sessionGeneration : null);
    }

    public static synchronized SessionManager getInstance(Context context) {
        if (instance == null) instance = new SessionManager(context);
        return instance;
    }

    public static final class Snapshot {
        public final long generation;
        public final String accessToken;
        public final String refreshToken;

        private Snapshot(long generation, String accessToken, String refreshToken) {
            this.generation = generation;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(sessionGeneration, getAccessToken(), getRefreshToken());
    }

    public synchronized long beginLogin() {
        clear();
        loginPending = true;
        return sessionGeneration;
    }

    public synchronized boolean completeLogin(long generation, TokenPair tokens) {
        if (!loginPending || generation != sessionGeneration || !validTokens(tokens)) {
            return false;
        }
        if (!store(tokens, null, now(), 0)) return false;
        loginPending = false;
        return true;
    }

    public synchronized void cancelLogin(long generation) {
        if (loginPending && generation == sessionGeneration) clear();
    }

    static boolean validTokens(TokenPair tokens) {
        return tokens != null && tokens.getAccessToken() != null
                && !tokens.getAccessToken().isEmpty()
                && tokens.getRefreshToken() != null
                && !tokens.getRefreshToken().isEmpty();
    }

    private boolean store(TokenPair newTokens, Integer userId, OfflineAccess.Anchor anchor, int warned) {
        try {
            vault.save(new SessionVault.State(newTokens, userId, anchor, warned, directoryScope));
            tokens = newTokens;
            offlineAnchor = anchor;
            warningHour = warned;
            return true;
        } catch (IllegalStateException error) {
            Log.w("SessionManager", "Could not persist the local session");
            return false;
        }
    }

    public synchronized boolean replaceTokens(Snapshot expected, TokenPair tokens) {
        return matches(expected) && validTokens(tokens) && store(tokens, currentUserId, offlineAnchor, warningHour);
    }

    public synchronized boolean revokeIfCurrent(Snapshot expected) {
        if (!matches(expected)) return false;
        clear();
        return true;
    }

    private boolean matches(Snapshot expected) {
        return expected != null && expected.accessToken != null && expected.refreshToken != null
                && expected.generation == sessionGeneration && !loginPending
                && Objects.equals(expected.accessToken, getAccessToken())
                && Objects.equals(expected.refreshToken, getRefreshToken());
    }

    public synchronized String getAccessToken() {
        return tokens == null ? null : tokens.getAccessToken();
    }

    public synchronized String getRefreshToken() {
        return tokens == null ? null : tokens.getRefreshToken();
    }

    public synchronized boolean hasCredentials() {
        return validTokens(tokens) && !loginPending;
    }

    public synchronized boolean hasLocalSession() {
        return currentUserId != null && hasCredentials();
    }

    public synchronized boolean hasValidAccessToken() {
        String token = getAccessToken();
        return token != null && !JwtUtils.isExpired(token);
    }

    public LiveData<Long> observeActiveSession() {
        return activeSession;
    }

    public LiveData<Long> observeOnlineVerification() {
        return onlineVerification;
    }

    public synchronized boolean requiresOnlineVerification() {
        return hasLocalSession() && offlineAge() >= OfflineAccess.LIMIT;
    }

    public synchronized long nextOfflineCheckDelay() {
        return OfflineAccess.nextCheckDelay(offlineAge());
    }

    public synchronized int takeOfflineWarningMinutes() {
        if (!hasLocalSession()) return 0;
        long age = offlineAge();
        int hour = OfflineAccess.warningHour(age, warningHour);
        if (hour == 0 || !store(tokens, currentUserId, offlineAnchor, hour)) return 0;
        return (int) ((OfflineAccess.LIMIT - age + 59_999) / 60_000);
    }

    private long offlineAge() {
        return OfflineAccess.age(offlineAnchor, System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount);
    }

    private OfflineAccess.Anchor now() {
        return new OfflineAccess.Anchor(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount);
    }

    private static int readBootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException error) {
            return -1;
        }
    }

    public synchronized User getCurrentUser() { return currentUser; }
    public synchronized Integer getCurrentUserId() { return currentUserId; }
    public synchronized long getSessionGeneration() { return sessionGeneration; }
    public synchronized boolean isGenerationCurrent(long generation) {
        return generation == sessionGeneration;
    }

    public synchronized boolean setCurrentUser(long generation, User user) {
        if (generation != sessionGeneration || loginPending || getAccessToken() == null
                || user == null || user.getId() == null || user.getId() <= 0) return false;
        if (currentUserId != null && !currentUserId.equals(user.getId())) {
            clear();
            return false;
        }
        if (currentUser != null && (!Objects.equals(currentUser.getType(), user.getType())
                || agencyId(currentUser) != agencyId(user))) {
            directoryScope = newDirectoryScope();
        }
        OfflineAccess.Anchor verified = now();
        if (!store(tokens, user.getId(), verified, 0)) return false;
        if (currentUserId == null) {
            currentUserId = user.getId();
            activeSession.postValue(sessionGeneration);
        }
        currentUser = user;
        onlineVerification.postValue(verified.wallTime());
        return true;
    }

    public synchronized boolean isSessionActive(long generation) {
        return generation == sessionGeneration && currentUserId != null && !loginPending;
    }

    public synchronized String getDirectoryScope(long generation) {
        return isSessionActive(generation) && !requiresOnlineVerification() ? directoryScope : null;
    }

    private static int agencyId(User user) {
        return user.getConciergerie() == null ? 0 : user.getConciergerie().getId();
    }

    private static String newDirectoryScope() {
        return java.util.UUID.randomUUID().toString();
    }

    public synchronized long getWriteRevision() {
        return writeRevision;
    }

    public synchronized void recordWrite(long generation) {
        if (isSessionActive(generation)) writeRevision++;
    }

    public synchronized AppDatabase getDatabase(long generation) {
        if (!isSessionActive(generation)) {
            throw new IllegalStateException("No active session or obsolete session");
        }
        return AppDatabase.getInstance(appContext,
                "myconciergerie_user_" + currentUserId + ".db");
    }

    public synchronized void clear() {
        sessionGeneration++;
        directoryScope = newDirectoryScope();
        loginPending = false;
        currentUser = null;
        currentUserId = null;
        tokens = null;
        offlineAnchor = null;
        warningHour = 0;
        try {
            vault.clear();
        } finally {
            activeSession.postValue(null);
            RentalReminders.cancel(appContext);
            BusinessSync.cancelSchedule(appContext);
            AppDatabase.closeInstance();
        }
    }
}
