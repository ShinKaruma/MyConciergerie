package com.ShinKaruma.conciergerie.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "schedule_snapshots")
public class ScheduleSnapshot {
    @PrimaryKey
    @NonNull
    public final String kind;

    @NonNull
    public final String payload;

    public ScheduleSnapshot(@NonNull String kind, @NonNull String payload) {
        this.kind = kind;
        this.payload = payload;
    }
}
