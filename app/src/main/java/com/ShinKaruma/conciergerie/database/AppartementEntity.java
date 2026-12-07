package com.ShinKaruma.conciergerie.database;

import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.ColumnInfo;

@Entity(tableName = "appartements", indices = {@androidx.room.Index(value = {"server_id", "user_id"}, unique = true)})
public class AppartementEntity {
    @PrimaryKey(autoGenerate = true)
    public int id;

    @ColumnInfo(name = "user_id")
    public int userId;

    @ColumnInfo(name = "server_id")
    public int serverId;

    @ColumnInfo(name = "name")
    public String name;

    // Additional fields can be added as needed
}
