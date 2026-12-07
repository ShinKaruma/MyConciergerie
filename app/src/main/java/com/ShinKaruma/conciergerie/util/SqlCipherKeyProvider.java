package com.ShinKaruma.conciergerie.util;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class SqlCipherKeyProvider {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS_PREFIX = "sqlcipher_aes_gcm_v1_";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static final int KEY_SIZE = 256;
    private static final int PASSPHRASE_SIZE = 32;
    private static final int IV_SIZE = 12;
    private static final int TAG_SIZE = 128;

    private SqlCipherKeyProvider() {
    }

    @NonNull
    public static synchronized byte[] getKey(
            @NonNull Context context,
            @NonNull String dbName
    ) {
        if (dbName.isEmpty()
                || dbName.contains("/")
                || dbName.contains("\\")
                || dbName.equals(".")
                || dbName.equals("..")) {
            throw new IllegalArgumentException("Invalid database name");
        }

        try {
            String identifier = getIdentifier(dbName);
            String alias = ALIAS_PREFIX + identifier;

            File directory = new File(
                    context.getNoBackupFilesDir(),
                    "sqlcipher_keys"
            );

            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("Cannot create key directory");
            }

            AtomicFile keyFile = new AtomicFile(
                    new File(directory, identifier + ".key")
            );

            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);

            if (keyFile.getBaseFile().exists()
                    || new File(
                    keyFile.getBaseFile().getPath() + ".bak"
            ).exists()) {

                SecretKey key = (SecretKey) keyStore.getKey(alias, null);

                if (key == null) {
                    throw new GeneralSecurityException(
                            "Database encryption key unavailable"
                    );
                }

                return decryptPassphrase(
                        key,
                        keyFile.readFully()
                );
            }

            // Never replace a missing passphrase for an existing database.
            if (context.getDatabasePath(dbName).exists()) {
                throw new GeneralSecurityException(
                        "Existing database has no recoverable passphrase"
                );
            }

            SecretKey key = getOrCreateSecretKey(keyStore, alias);

            byte[] passphrase = new byte[PASSPHRASE_SIZE];
            new SecureRandom().nextBytes(passphrase);

            try {
                byte[] encrypted = encryptPassphrase(key, passphrase);
                writeAtomically(keyFile, encrypted);

                return passphrase;
            } catch (IOException | GeneralSecurityException e) {
                Arrays.fill(passphrase, (byte) 0);
                throw e;
            }

        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException(
                    "Unable to retrieve SQLCipher passphrase",
                    e
            );
        }
    }

    private static SecretKey getOrCreateSecretKey(
            KeyStore keyStore,
            String alias
    ) throws GeneralSecurityException {

        if (keyStore.containsAlias(alias)) {
            return (SecretKey) keyStore.getKey(alias, null);
        }

        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                KEYSTORE
        );

        generator.init(
                new KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT
                                | KeyProperties.PURPOSE_DECRYPT
                )
                        .setKeySize(KEY_SIZE)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(
                                KeyProperties.ENCRYPTION_PADDING_NONE
                        )
                        .setUserAuthenticationRequired(false)
                        .setRandomizedEncryptionRequired(true)
                        .build()
        );

        return generator.generateKey();
    }

    private static byte[] encryptPassphrase(
            SecretKey key,
            byte[] passphrase
    ) throws GeneralSecurityException {

        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);

        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(passphrase);

        if (iv.length != IV_SIZE) {
            throw new GeneralSecurityException("Unexpected IV size");
        }

        byte[] result = new byte[iv.length + encrypted.length];

        System.arraycopy(iv, 0, result, 0, iv.length);

        System.arraycopy(
                encrypted,
                0,
                result,
                iv.length,
                encrypted.length
        );

        return result;
    }

    private static byte[] decryptPassphrase(
            SecretKey key,
            byte[] data
    ) throws GeneralSecurityException {

        if (data.length != IV_SIZE + PASSPHRASE_SIZE + TAG_SIZE / 8) {
            throw new GeneralSecurityException(
                    "Invalid encrypted passphrase"
            );
        }

        byte[] iv = Arrays.copyOfRange(data, 0, IV_SIZE);

        byte[] encrypted = Arrays.copyOfRange(
                data,
                IV_SIZE,
                data.length
        );

        Cipher cipher = Cipher.getInstance(TRANSFORMATION);

        cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                new GCMParameterSpec(TAG_SIZE, iv)
        );

        return cipher.doFinal(encrypted);
    }

    private static void writeAtomically(
            AtomicFile file,
            byte[] data
    ) throws IOException {

        FileOutputStream stream = file.startWrite();

        try {
            stream.write(data);
            file.finishWrite(stream);

        } catch (IOException e) {
            file.failWrite(stream);
            throw e;
        }
    }

    private static String getIdentifier(
            String dbName
    ) throws GeneralSecurityException {

        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(dbName.getBytes(StandardCharsets.UTF_8));

        return Base64.encodeToString(
                hash,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING
        );
    }
}