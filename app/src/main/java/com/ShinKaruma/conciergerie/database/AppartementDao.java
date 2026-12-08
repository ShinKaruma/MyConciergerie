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
public interface AppartementDao {
    @Query("SELECT * FROM appartements")
    LiveData<List<AppartementEntity>> getAllAppartements();

    @Query("SELECT * FROM appartements WHERE id = :id")
    LiveData<AppartementEntity> getAppartementById(int id);

    @Query("SELECT * FROM appartements WHERE user_id = :userId ORDER BY id")
    LiveData<List<AppartementEntity>> observeForUser(int userId);

    @Query("SELECT * FROM appartements WHERE user_id = :userId ORDER BY id")
    List<AppartementEntity> findForUser(int userId);

    @Upsert
    void upsertAll(List<AppartementEntity> appartements);

    @Transaction
    default void replaceForUser(int userId, List<AppartementEntity> appartements) {
        Map<Integer, AppartementEntity> oldRows = new HashMap<>();
        for (AppartementEntity row : findForUser(userId)) {
            oldRows.put(row.serverId, row);
        }

        for (AppartementEntity row : appartements) {
            if (row.userId != userId) {
                throw new IllegalArgumentException("Apartment belongs to another account");
            }
            AppartementEntity existing = oldRows.remove(row.serverId);
            if (existing != null) {
                row.id = existing.id;
            }
        }

        upsertAll(appartements);
        for (AppartementEntity removed : oldRows.values()) {
            delete(removed);
        }
    }

    @Insert
    void insert(AppartementEntity appartement);

    @Update
    void update(AppartementEntity appartement);

    @Delete
    void delete(AppartementEntity appartement);
}
