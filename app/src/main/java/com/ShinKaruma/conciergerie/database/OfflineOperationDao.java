package com.ShinKaruma.conciergerie.database;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface OfflineOperationDao {
    @Insert long insert(OfflineOperation operation);
    @Update void update(OfflineOperation operation);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND sequence = :sequence")
    OfflineOperation find(int user, long sequence);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND conflictId = :conflict "
            + "AND state = 'CONFLICT' ORDER BY sequence DESC LIMIT 1")
    OfflineOperation forConflict(int user, int conflict);

    @Query("UPDATE offline_operations SET predecessor = :replacement WHERE userId = :user AND predecessor = :old")
    void replacePredecessor(int user, long old, long replacement);

    @Query("UPDATE offline_operations SET parentOperation = :replacement WHERE userId = :user AND parentOperation = :old")
    void replaceParent(int user, long old, long replacement);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND entity = :entity AND localId = :id "
            + "AND projected = 1 AND state != 'ABANDONED' ORDER BY sequence DESC LIMIT 1")
    OfflineOperation latest(int user, String entity, int id);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND agencyId = :agency "
            + "AND state IN ('PENDING','RETRY','SENDING') AND retryAt <= :now "
            + "ORDER BY CASE WHEN entity = 'proprietaires' THEN 0 ELSE 1 END, sequence")
    List<OfflineOperation> ready(int user, int agency, long now);

    @Query("UPDATE offline_operations SET state = 'ABANDONED', failure = 'agency_changed', projected = 0 "
            + "WHERE userId = :user AND agencyId != :agency AND state NOT IN ('CONFIRMED','ABANDONED')")
    void quarantineOtherAgencies(int user, int agency);

    @Query("UPDATE offline_operations SET projected = 0 WHERE userId = :user AND agencyId != :agency")
    void clearOtherProjections(int user, int agency);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND projected = 1 ORDER BY sequence")
    List<OfflineOperation> projections(int user);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND state NOT IN ('CONFIRMED','ABANDONED') ORDER BY sequence")
    LiveData<List<OfflineOperation>> observeUnfinished(int user);

    @Query("SELECT * FROM offline_operations WHERE userId = :user AND state = 'CONFIRMED' AND projected = 0 "
            + "AND agencyId = (SELECT CAST(payload AS INTEGER) FROM schedule_snapshots WHERE kind = 'offline_agency') "
            + "ORDER BY sequence DESC LIMIT 10")
    LiveData<List<OfflineOperation>> observeRecentConfirmations(int user);

    @Query("SELECT EXISTS(SELECT 1 FROM offline_operations WHERE userId = :user AND action = 'POST' "
            + "AND state IN ('SENDING','RETRY') AND attempts > 0)")
    boolean hasUncertainCreations(int user);

    @Query("SELECT localId FROM offline_operations WHERE userId = :user AND entity = 'locations' "
            + "AND action = 'POST' AND remoteId = :remote")
    Integer reminderIdentity(int user, int remote);

    @Query("SELECT EXISTS(SELECT 1 FROM offline_operations WHERE userId = :user AND projected = 1)")
    boolean hasProjections(int user);

    @Query("SELECT remoteId FROM offline_operations WHERE userId = :user AND entity = :entity "
            + "AND localId = :localId AND projected = 0 AND remoteId > 0 ORDER BY sequence DESC LIMIT 1")
    LiveData<Integer> observeReconciled(int user, String entity, int localId);

    @Query("SELECT remoteId FROM offline_operations WHERE userId = :user AND entity = :entity "
            + "AND localId = :localId AND remoteId > 0 ORDER BY sequence DESC LIMIT 1")
    Integer remoteId(int user, String entity, int localId);
}
