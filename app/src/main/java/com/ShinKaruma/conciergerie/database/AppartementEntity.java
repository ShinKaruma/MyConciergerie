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

    public String address;
    public String ownerName;
    public String ownerColor;

    @ColumnInfo(defaultValue = "0")
    public int kitsAvailable;

    @ColumnInfo(defaultValue = "0")
    public boolean occupied;

    @ColumnInfo(defaultValue = "0")
    public boolean detailsSynced;
}
