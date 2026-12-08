package com.ShinKaruma.conciergerie.database;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.util.SqlCipherKeyProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AppDatabaseTest {

    private Context context;

    private String databaseA;
    private String databaseB;

    @Before
    public void setUp() {
        context = InstrumentationRegistry
                .getInstrumentation()
                .getTargetContext();

        databaseA = "test_offline_a_" + UUID.randomUUID() + ".db";
        databaseB = "test_offline_b_" + UUID.randomUUID() + ".db";
    }

    @After
    public void tearDown() throws Exception {
        AppDatabase.closeInstance();

        deleteTestDatabase(databaseA);
        deleteTestDatabase(databaseB);
    }

    @Test
    public void passphraseHasCorrectLength() {
        byte[] key = SqlCipherKeyProvider.getKey(
                context, databaseA
        );

        assertNotNull(key);
        assertEquals(32, key.length);
    }

    @Test
    public void passphraseIsPersistent() {
        byte[] firstKey = SqlCipherKeyProvider.getKey(
                context, databaseA
        );

        byte[] secondKey = SqlCipherKeyProvider.getKey(
                context, databaseA
        );

        assertArrayEquals(firstKey, secondKey);
    }

    @Test
    public void databasesHaveDifferentPassphrases() {
        byte[] firstKey = SqlCipherKeyProvider.getKey(
                context, databaseA
        );

        byte[] secondKey = SqlCipherKeyProvider.getKey(
                context, databaseB
        );

        assertFalse(Arrays.equals(firstKey, secondKey));
    }

    @Test
    public void encryptedDatabaseCanBeOpened() {
        AppDatabase database = AppDatabase.getInstance(
                context, databaseA
        );

        assertNotNull(database);

        // Force actual database opening.
        database.getOpenHelper().getWritableDatabase();

        assertTrue(database.isOpen());
        assertTrue(context.getDatabasePath(databaseA).exists());

        try (Cursor cursor = database.getOpenHelper()
                .getReadableDatabase()
                .query("PRAGMA cipher_version")) {

            assertTrue(cursor.moveToFirst());
            assertFalse(cursor.getString(0).isEmpty());
        }
    }

    @Test
    public void dataSurvivesDatabaseReopening() {
        AppDatabase database = AppDatabase.getInstance(
                context, databaseA
        );

        AppartementEntity appartement = new AppartementEntity();

        appartement.serverId = 100;
        appartement.userId = 42;
        appartement.name = "Appartement de test";

        database.appartementDao().insert(appartement);

        AppDatabase.closeInstance();

        database = AppDatabase.getInstance(context, databaseA);

        try (Cursor cursor = database.getOpenHelper()
                .getReadableDatabase()
                .query(
                        "SELECT name FROM appartements WHERE server_id = 100"
                )) {

            assertTrue(cursor.moveToFirst());
            assertEquals(
                    "Appartement de test",
                    cursor.getString(0)
            );
        }
    }

    @Test
    public void switchingWithoutClosingIsRejected() {
        AppDatabase.getInstance(context, databaseA);

        try {
            AppDatabase.getInstance(context, databaseB);
            fail("Database switching should have been rejected");

        } catch (IllegalStateException expected) {
            // Expected behavior.
        }
    }

    @Test
    public void databasesAreIsolated() {
        AppDatabase firstDatabase = AppDatabase.getInstance(
                context, databaseA
        );

        AppartementEntity appartement = new AppartementEntity();

        appartement.serverId = 100;
        appartement.userId = 42;
        appartement.name = "Appartement utilisateur A";

        firstDatabase.appartementDao().insert(appartement);

        assertEquals(1, countAppartements(firstDatabase));

        AppDatabase.closeInstance();

        AppDatabase secondDatabase = AppDatabase.getInstance(
                context, databaseB
        );

        assertEquals(0, countAppartements(secondDatabase));

        AppDatabase.closeInstance();

        firstDatabase = AppDatabase.getInstance(
                context, databaseA
        );

        assertEquals(1, countAppartements(firstDatabase));
    }

    @Test
    public void databaseCannotBeReadWithoutEncryptionKey() {
        AppDatabase database = AppDatabase.getInstance(
                context, databaseA
        );

        database.getOpenHelper().getWritableDatabase();

        AppDatabase.closeInstance();

        File databaseFile = context.getDatabasePath(databaseA);

        assertTrue(databaseFile.exists());
        assertTrue(databaseFile.length() > 0);

        SQLiteDatabase unencryptedDatabase = null;

        try {
            unencryptedDatabase = SQLiteDatabase.openDatabase(
                    databaseFile.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY
            );

            try (Cursor cursor = unencryptedDatabase.rawQuery(
                    "SELECT COUNT(*) FROM appartements",
                    null
            )) {
                cursor.moveToFirst();
                fail("Encrypted database was readable without its key");
            }

        } catch (SQLiteException expected) {
            // Standard SQLite must not read the encrypted database.

        } finally {
            if (unencryptedDatabase != null) {
                unencryptedDatabase.close();
            }
        }
    }

    @Test
    public void apartmentRefreshKeepsIdsAndPersistsAcrossReopen() {
        AppartementDao dao = AppDatabase.getInstance(context, databaseA).appartementDao();
        AppartementEntity initial = new AppartementEntity();
        initial.userId = 42;
        initial.serverId = 100;
        initial.name = "Appartement initial";

        AppartementEntity stale = new AppartementEntity();
        stale.userId = 42;
        stale.serverId = 101;
        stale.name = "Appartement retiré";

        dao.replaceForUser(42, Arrays.asList(initial, stale));
        int localId = dao.findForUser(42).get(0).id;

        AppartementEntity updated = new AppartementEntity();
        updated.userId = 42;
        updated.serverId = 100;
        updated.name = "Appartement actualisé";
        updated.address = "5 rue du Port";
        updated.ownerName = "Propriétaire Test";
        updated.kitsAvailable = 2;
        updated.occupied = true;
        dao.replaceForUser(42, Collections.singletonList(updated));

        AppDatabase.closeInstance();
        dao = AppDatabase.getInstance(context, databaseA).appartementDao();
        List<AppartementEntity> restored = dao.findForUser(42);
        assertEquals(1, restored.size());
        AppartementEntity cached = restored.get(0);
        assertEquals(localId, cached.id);
        assertEquals(100, cached.serverId);
        assertEquals("Appartement actualisé", cached.name);
        assertEquals("5 rue du Port", cached.address);
        assertEquals("Propriétaire Test", cached.ownerName);
        assertEquals(2, cached.kitsAvailable);
        assertTrue(cached.occupied);
        assertTrue(dao.findForUser(43).isEmpty());
    }

    private int countAppartements(AppDatabase database) {
        try (Cursor cursor = database.getOpenHelper()
                .getReadableDatabase()
                .query("SELECT COUNT(*) FROM appartements")) {

            assertTrue(cursor.moveToFirst());

            return cursor.getInt(0);
        }
    }

    private void deleteTestDatabase(String databaseName)
            throws Exception {

        context.deleteDatabase(databaseName);

        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(databaseName.getBytes(StandardCharsets.UTF_8));

        String identifier = Base64.encodeToString(
                hash,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING
        );

        File directory = new File(
                context.getNoBackupFilesDir(),
                "sqlcipher_keys"
        );

        File keyFile = new File(directory, identifier + ".key");

        new android.util.AtomicFile(keyFile).delete();

        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);

        keyStore.deleteEntry(
                "sqlcipher_aes_gcm_v1_" + identifier
        );
    }
}