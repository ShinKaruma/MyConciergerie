package com.ShinKaruma.conciergerie.database;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import com.ShinKaruma.conciergerie.util.SqlCipherKeyProvider;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

@Database(
        entities = {
                AppartementEntity.class,
                LocationEntity.class
        },
        version = 1,
        exportSchema = true
)
@TypeConverters(DateConverter.class)
public abstract class AppDatabase extends RoomDatabase {

    static {
        System.loadLibrary("sqlcipher");
    }

    private static AppDatabase INSTANCE;
    private static String currentDatabaseName;

    public abstract AppartementDao appartementDao();

    public abstract LocationDao locationDao();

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
                new SupportOpenHelperFactory(key);

        INSTANCE = Room.databaseBuilder(
                        appContext,
                        AppDatabase.class,
                        dbName
                )
                .openHelperFactory(factory)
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