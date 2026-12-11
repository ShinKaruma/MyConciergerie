package com.ShinKaruma.conciergerie.database;

import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.ColumnInfo;
import java.util.Date;

@Entity(tableName = "locations", indices = {@androidx.room.Index(value = {"server_id", "appartement_id"}, unique = true)})
public class LocationEntity {
    @PrimaryKey(autoGenerate = true)
    public int id;

    @ColumnInfo(name = "appartement_id")
    public int appartementId;

    @ColumnInfo(name = "server_id")
    public int serverId;

    @ColumnInfo(name = "start_date")
    public Date startDate;

    @ColumnInfo(name = "end_date")
    public Date endDate;

    public String tenantName;

    @ColumnInfo(defaultValue = "0")
    public int displayOrder;

    public boolean isActiveAt(Date now) {
        return startDate != null && endDate != null && !startDate.after(now) && !endDate.before(now);
    }
}
