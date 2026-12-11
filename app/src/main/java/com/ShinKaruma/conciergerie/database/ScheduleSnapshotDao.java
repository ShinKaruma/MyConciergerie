package com.ShinKaruma.conciergerie.database;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

@Dao
public interface ScheduleSnapshotDao {
    @Query("SELECT * FROM schedule_snapshots WHERE kind = :kind")
    LiveData<ScheduleSnapshot> observe(String kind);

    @Query("SELECT * FROM schedule_snapshots WHERE kind = :kind")
    ScheduleSnapshot find(String kind);

    @Query("DELETE FROM schedule_snapshots WHERE kind LIKE :pattern")
    void deleteMatching(String pattern);

    @Upsert
    void save(ScheduleSnapshot snapshot);
}
