package com.ShinKaruma.conciergerie.database;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Insert;
import androidx.room.Transaction;
import androidx.room.Upsert;
import androidx.room.Update;
import androidx.room.Delete;
import androidx.lifecycle.LiveData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Dao
public interface LocationDao {
    @Query("SELECT * FROM locations")
    LiveData<List<LocationEntity>> getAllLocations();

    @Query("SELECT * FROM locations WHERE id = :id")
    LiveData<LocationEntity> getLocationById(int id);

    @Query("DELETE FROM locations WHERE server_id = :serverId")
    void deleteByServerId(int serverId);

    @Query("UPDATE locations SET start_date = :start, end_date = :end WHERE server_id = :serverId")
    void updateDatesByServerId(int serverId, java.util.Date start, java.util.Date end);

    @Query("SELECT * FROM locations WHERE appartement_id = :appartementId ORDER BY displayOrder")
    List<LocationEntity> findForAppartement(int appartementId);

    @Upsert
    void upsertAll(List<LocationEntity> locations);

    @Transaction
    default void replaceForAppartement(int appartementId, List<LocationEntity> locations) {
        Map<Integer, LocationEntity> oldRows = new HashMap<>();
        for (LocationEntity row : findForAppartement(appartementId)) {
            oldRows.put(row.serverId, row);
        }
        for (LocationEntity row : locations) {
            row.appartementId = appartementId;
            LocationEntity existing = oldRows.remove(row.serverId);
            if (existing != null) {
                row.id = existing.id;
            }
        }
        upsertAll(locations);
        for (LocationEntity removed : oldRows.values()) {
            delete(removed);
        }
    }

    @Insert
    void insert(LocationEntity location);

    @Update
    void update(LocationEntity location);

    @Delete
    void delete(LocationEntity location);
}
