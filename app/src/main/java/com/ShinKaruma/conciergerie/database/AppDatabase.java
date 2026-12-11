package com.ShinKaruma.conciergerie.database;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.ShinKaruma.conciergerie.util.SqlCipherKeyProvider;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

@Database(
        entities = {
                AppartementEntity.class,
                LocationEntity.class,
                ScheduleSnapshot.class,
                OfflineOperation.class
        },
        version = 6,
        exportSchema = true
)
@TypeConverters(DateConverter.class)
public abstract class AppDatabase extends RoomDatabase {

    static {
        System.loadLibrary("sqlcipher");
    }

    private static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE appartements ADD COLUMN address TEXT");
            database.execSQL("ALTER TABLE appartements ADD COLUMN ownerName TEXT");
            database.execSQL("ALTER TABLE appartements ADD COLUMN kitsAvailable INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE appartements ADD COLUMN occupied INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS schedule_snapshots "
                    + "(kind TEXT NOT NULL PRIMARY KEY, payload TEXT NOT NULL)");
        }
    };

    private static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE appartements ADD COLUMN detailsSynced INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE locations ADD COLUMN tenantName TEXT");
            database.execSQL("ALTER TABLE locations ADD COLUMN displayOrder INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE appartements ADD COLUMN ownerColor TEXT");
        }
    };

    private static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE offline_operations (sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "operationId TEXT NOT NULL, userId INTEGER NOT NULL, agencyId INTEGER NOT NULL, "
                    + "entity TEXT NOT NULL, localId INTEGER NOT NULL, "
                    + "action TEXT NOT NULL, payload TEXT NOT NULL, original TEXT, proposed TEXT, baseRevision INTEGER NOT NULL, "
                    + "createdAt INTEGER NOT NULL, state TEXT NOT NULL, attempts INTEGER NOT NULL, retryAt INTEGER NOT NULL, "
                    + "failure TEXT, predecessor INTEGER, parentOperation INTEGER, remoteId INTEGER NOT NULL, "
                    + "remoteRevision INTEGER NOT NULL, parentId INTEGER NOT NULL, projected INTEGER NOT NULL, "
                    + "conflictId INTEGER, resolutionId INTEGER)");
            database.execSQL("CREATE UNIQUE INDEX index_offline_operations_operationId ON offline_operations (operationId)");
            database.execSQL("CREATE INDEX index_offline_operations_userId_entity_localId ON offline_operations (userId, entity, localId)");
        }
    };

    public abstract OfflineOperationDao offlineOperationDao();
    private static AppDatabase INSTANCE;
    private static String currentDatabaseName;

    public abstract AppartementDao appartementDao();

    public abstract LocationDao locationDao();

    public abstract ScheduleSnapshotDao scheduleSnapshotDao();

    @NonNull
    public static synchronized AppDatabase getInstance(
            @NonNull Context context,
            @NonNull String dbName
    ) {
        if (INSTANCE != null) {
            if (!dbName.equals(currentDatabaseName)) {
                throw new IllegalStateException(
                        "Close the current database before switching accounts"
                );
            }

            return INSTANCE;
        }

        Context appContext = context.getApplicationContext();

        byte[] key = SqlCipherKeyProvider.getKey(
                appContext,
                dbName
        );

        SupportOpenHelperFactory factory =
                new SupportOpenHelperFactory(key, null, false, 1);

        INSTANCE = Room.databaseBuilder(
                        appContext,
                        AppDatabase.class,
                        dbName
                )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build();

        currentDatabaseName = dbName;

        return INSTANCE;
    }

    public static synchronized void closeInstance() {
        if (INSTANCE != null) {
            INSTANCE.close();
            INSTANCE = null;
            currentDatabaseName = null;
        }
    }
}