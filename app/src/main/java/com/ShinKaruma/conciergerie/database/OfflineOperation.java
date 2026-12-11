package com.ShinKaruma.conciergerie.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "offline_operations", indices = {
        @Index(value = {"operationId"}, unique = true),
        @Index(value = {"userId", "entity", "localId"})
})
public final class OfflineOperation {
    public static final String PENDING = "PENDING";
    public static final String SENDING = "SENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String RETRY = "RETRY";
    public static final String CONFLICT = "CONFLICT";
    public static final String REJECTED = "REJECTED";
    public static final String ABANDONED = "ABANDONED";

    @PrimaryKey(autoGenerate = true) public long sequence;
    @NonNull public String operationId = "";
    public int userId;
    public int agencyId;
    @NonNull public String entity = "";
    public int localId;
    @NonNull public String action = "";
    @NonNull public String payload = "{}";
    public String original;
    public String proposed;
    public int baseRevision;
    public long createdAt;
    @NonNull public String state = PENDING;
    public int attempts;
    public long retryAt;
    public String failure;
    public Long predecessor;
    public Long parentOperation;
    public int remoteId;
    public int remoteRevision;
    public int parentId;
    public boolean projected = true;
    public Integer conflictId;
    public Integer resolutionId;
}
