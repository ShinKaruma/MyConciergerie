package com.ShinKaruma.conciergerie.network;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SessionVault {
    static final String LEGACY = "auth_prefs";
    static final String SEALED = "secure_session";
    private static final String ALIAS = "myconciergerie_session_aes_gcm_v1";
    private static final int IV_BYTES = 12;
    private static final String ACCESS = "access_token";
    private static final String REFRESH = "refresh_token";
    private static final String USER_ID = "user_id";
    private static final String SESSION = "session";
    private final SharedPreferences encrypted;
    private final SharedPreferences legacy;

    record State(TokenPair tokens, Integer userId, OfflineAccess.Anchor anchor, int warningHour, String directoryScope) {
        State(TokenPair tokens, Integer userId, OfflineAccess.Anchor anchor, int warningHour) {
            this(tokens, userId, anchor, warningHour, null);
        }
    }

    SessionVault(Context context) {
        encrypted = context.getSharedPreferences(SEALED, Context.MODE_PRIVATE);
        legacy = context.getSharedPreferences(LEGACY, Context.MODE_PRIVATE);
    }

    State load() {
        try {
            String sealed = encrypted.getString(SESSION, null);
            if (sealed != null) {
                State state = decrypt(sealed);
                // A restart between saving and removing the legacy copy must finish migration.
                removeLegacy();
                return state;
            }
            String access = legacy.getString(ACCESS, null);
            String refresh = legacy.getString(REFRESH, null);
            if (access != null && !access.isEmpty() && refresh != null && !refresh.isEmpty()) {
                int id = legacy.getInt(USER_ID, 0);
                State state = new State(new TokenPair(access, refresh), id > 0 ? id : null, null, 0);
                save(state);
                removeLegacy();
                return state;
            }
            removeLegacy();
        } catch (Exception error) {
            // Fail closed on corruption or Keystore failure. Do not recover from stale credentials.
            Log.w("SessionVault", "Could not open the saved session");
        }
        return new State(null, null, null, 0);
    }

    void save(State state) {
        try {
            JSONObject data = new JSONObject()
                    .put(ACCESS, state.tokens().getAccessToken())
                    .put(REFRESH, state.tokens().getRefreshToken())
                    .put(USER_ID, state.userId())
                    .put("offline_warning_hour", state.warningHour())
                    .put("directory_scope", state.directoryScope());
            if (state.anchor() != null) {
                data.put("verified_at", state.anchor().wallTime())
                        .put("verified_elapsed", state.anchor().elapsedTime())
                        .put("verified_boot", state.anchor().bootCount());
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            byte[] iv = cipher.getIV();
            if (iv.length != IV_BYTES) throw new GeneralSecurityException("Unexpected IV size");
            byte[] ciphertext = cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            byte[] blob = Arrays.copyOf(iv, iv.length + ciphertext.length);
            System.arraycopy(ciphertext, 0, blob, iv.length, ciphertext.length);
            if (!encrypted.edit().putString(SESSION, Base64.encodeToString(blob, Base64.NO_WRAP)).commit()) {
                throw new IllegalStateException("Session could not be saved");
            }
        } catch (GeneralSecurityException | JSONException error) {
            throw new IllegalStateException("Session encryption failed", error);
        }
    }

    void clear() {
        removeLegacy();
        if (!encrypted.edit().clear().commit()) {
            throw new IllegalStateException("Session could not be removed");
        }
    }

    private void removeLegacy() {
        if (!legacy.getAll().isEmpty() && !legacy.edit().clear().commit()) {
            throw new IllegalStateException("Legacy session could not be removed");
        }
    }

    private State decrypt(String sealed) throws GeneralSecurityException, JSONException {
        byte[] blob = Base64.decode(sealed, Base64.NO_WRAP);
        if (blob.length <= IV_BYTES + 16) throw new GeneralSecurityException("Invalid stored session");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, blob, 0, IV_BYTES));
        JSONObject data = new JSONObject(new String(
                cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES), StandardCharsets.UTF_8));
        int id = data.optInt(USER_ID, 0);
        long verified = data.optLong("verified_at", 0);
        OfflineAccess.Anchor anchor = verified > 0
                ? new OfflineAccess.Anchor(verified, data.optLong("verified_elapsed", 0), data.optInt("verified_boot", -1))
                : null;
        return new State(new TokenPair(data.getString(ACCESS), data.getString(REFRESH)),
                id > 0 ? id : null, anchor, data.optInt("offline_warning_hour", 0),
                data.optString("directory_scope", null));
    }

    private SecretKey key(boolean create) throws GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        try {
            store.load(null);
        } catch (java.io.IOException error) {
            throw new GeneralSecurityException(error);
        }
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        if (!create) throw new GeneralSecurityException("Session key unavailable");

        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}
