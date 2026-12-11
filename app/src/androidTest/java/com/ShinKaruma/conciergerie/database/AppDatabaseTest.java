package com.ShinKaruma.conciergerie.database;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.util.Base64;

import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;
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
    public void migratesEncryptedVersionFourCache() {
        checkMigration(4, null);
    }

    @Test
    public void migratesEncryptedVersionFiveCacheKeepingOwnerColor() {
        checkMigration(5, "#6633AA");
    }

    private void checkMigration(int version, String expectedColor) {
        System.loadLibrary("sqlcipher");
        byte[] key = SqlCipherKeyProvider.getKey(context, databaseA);
        SupportSQLiteOpenHelper.Configuration v4 = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseA)
                .callback(new SupportSQLiteOpenHelper.Callback(version) {
                    @Override
                    public void onCreate(SupportSQLiteDatabase db) {
                        db.execSQL("CREATE TABLE appartements (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, user_id INTEGER NOT NULL, server_id INTEGER NOT NULL, name TEXT, address TEXT, ownerName TEXT, kitsAvailable INTEGER NOT NULL DEFAULT 0, occupied INTEGER NOT NULL DEFAULT 0, detailsSynced INTEGER NOT NULL DEFAULT 0)");
                        db.execSQL("CREATE UNIQUE INDEX index_appartements_server_id_user_id ON appartements (server_id, user_id)");
                        db.execSQL("CREATE TABLE locations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, appartement_id INTEGER NOT NULL, server_id INTEGER NOT NULL, start_date INTEGER, end_date INTEGER, tenantName TEXT, displayOrder INTEGER NOT NULL DEFAULT 0)");
                        db.execSQL("CREATE UNIQUE INDEX index_locations_server_id_appartement_id ON locations (server_id, appartement_id)");
                        db.execSQL("CREATE TABLE schedule_snapshots (kind TEXT NOT NULL PRIMARY KEY, payload TEXT NOT NULL)");
                        db.execSQL("INSERT INTO appartements (id, user_id, server_id, name) VALUES (6, 8, 9, 'Saved apartment')");
                        if (version == 5) {
                            db.execSQL("ALTER TABLE appartements ADD COLUMN ownerColor TEXT");
                            db.execSQL("UPDATE appartements SET ownerColor = '#6633AA'");
                        }
                        db.execSQL("INSERT INTO locations (appartement_id, server_id, tenantName) VALUES (6, 10, 'Saved stay')");
                        db.execSQL("INSERT INTO schedule_snapshots VALUES ('planning', '[]')");
                    }

                    @Override
                    public void onUpgrade(SupportSQLiteDatabase db, int oldVersion, int newVersion) {
                        fail("The fixture must open at its original version");
                    }
                }).build();
        try (SupportSQLiteOpenHelper helper = new SupportOpenHelperFactory(key).create(v4)) {
            assertEquals(version, helper.getWritableDatabase().getVersion());
        }

        AppDatabase upgraded = AppDatabase.getInstance(context, databaseA);
        AppartementEntity row = upgraded.appartementDao().findByServerId(8, 9);
        assertEquals("Saved apartment", row.name);
        assertEquals(expectedColor, row.ownerColor);
        assertEquals("[]", upgraded.scheduleSnapshotDao().find("planning").payload);
        try (Cursor cursor = upgraded.getOpenHelper().getReadableDatabase().query("SELECT tenantName FROM locations")) {
            assertTrue(cursor.moveToFirst());
            assertEquals("Saved stay", cursor.getString(0));
        }
        OfflineOperation operation = new OfflineOperation();
        operation.operationId = UUID.randomUUID().toString();
        operation.userId = 8;
        operation.agencyId = 11;
        operation.entity = "locations";
        upgraded.offlineOperationDao().insert(operation);
        assertEquals(1, upgraded.offlineOperationDao().projections(8).size());
        row.ownerColor = "#6633AA";
        upgraded.appartementDao().update(row);
        assertEquals("#6633AA", upgraded.appartementDao().findByServerId(8, 9).ownerColor);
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