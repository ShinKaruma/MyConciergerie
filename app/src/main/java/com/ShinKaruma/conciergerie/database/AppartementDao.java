package com.ShinKaruma.conciergerie.database;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Insert;
import androidx.room.Update;
import androidx.room.Delete;
import androidx.lifecycle.LiveData;
import java.util.List;

@Dao
public interface AppartementDao {
    @Query("SELECT * FROM appartements")
    LiveData<List<AppartementEntity>> getAllAppartements();

    @Query("SELECT * FROM appartements WHERE id = :id")
    LiveData<AppartementEntity> getAppartementById(int id);

    @Insert
    void insert(AppartementEntity appartement);

    @Update
    void update(AppartementEntity appartement);

    @Delete
    void delete(AppartementEntity appartement);
}
