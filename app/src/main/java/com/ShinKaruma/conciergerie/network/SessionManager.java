package com.ShinKaruma.conciergerie.network;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.ShinKaruma.conciergerie.database.AppDatabase;
import com.ShinKaruma.conciergerie.notifications.RentalReminders;
import com.ShinKaruma.conciergerie.pojo.User;
import java.util.Objects;

public class SessionManager {
    private static SessionManager instance;
    private static final String PREF_NAME = "auth_prefs";
    private static final String KEY_ACCESS = "access_token";
    private static final String KEY_REFRESH = "refresh_token";
    private static final String KEY_USER_ID = "user_id";
    private final Context appContext;
    private final SharedPreferences prefs;
    private final MutableLiveData<Long> activeSession;
    private User currentUser;
    private Integer currentUserId;
    private long sessionGeneration;
    private boolean loginPending;

    private SessionManager(Context context) {
        appContext = context.getApplicationContext();
        prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int storedUserId = prefs.getInt(KEY_USER_ID, 0);
        if (storedUserId > 0 && getAccessToken() != null) {
            currentUserId = storedUserId;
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
        storeTokens(tokens);
        loginPending = false;
        return true;
    }

    public synchronized void cancelLogin(long generation) {
        if (loginPending && generation == sessionGeneration) clear();
    }

    private boolean validTokens(TokenPair tokens) {
        return tokens != null && tokens.getAccessToken() != null
                && !tokens.getAccessToken().isEmpty()
                && tokens.getRefreshToken() != null
                && !tokens.getRefreshToken().isEmpty();
    }

    private void storeTokens(TokenPair tokens) {
        prefs.edit().putString(KEY_ACCESS, tokens.getAccessToken())
                .putString(KEY_REFRESH, tokens.getRefreshToken()).apply();
    }

    public synchronized boolean replaceTokens(Snapshot expected, TokenPair tokens) {
        if (expected == null
                || expected.accessToken == null
                || expected.refreshToken == null
                || expected.generation != sessionGeneration
                || loginPending
                || !Objects.equals(expected.accessToken, getAccessToken())
                || !Objects.equals(expected.refreshToken, getRefreshToken())
                || !validTokens(tokens)) {
            return false;
        }
        storeTokens(tokens);
        return true;
    }

    public synchronized String getAccessToken() {
        return prefs.getString(KEY_ACCESS, null);
    }

    public synchronized String getRefreshToken() {
        return prefs.getString(KEY_REFRESH, null);
    }

    public synchronized boolean hasValidAccessToken() {
        String token = getAccessToken();
        return token != null && !JwtUtils.isExpired(token);
    }

    public LiveData<Long> observeActiveSession() {
        return activeSession;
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
        currentUser = user;
        if (currentUserId == null) {
            currentUserId = user.getId();
            prefs.edit().putInt(KEY_USER_ID, currentUserId).apply();
            activeSession.postValue(sessionGeneration);
        }
        return true;
    }

    public synchronized boolean isSessionActive(long generation) {
        return generation == sessionGeneration && currentUserId != null && !loginPending;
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
        loginPending = false;
        currentUser = null;
        currentUserId = null;
        prefs.edit().clear().apply();
        activeSession.postValue(null);
        RentalReminders.cancel(appContext);
        AppDatabase.closeInstance();
    }
}
