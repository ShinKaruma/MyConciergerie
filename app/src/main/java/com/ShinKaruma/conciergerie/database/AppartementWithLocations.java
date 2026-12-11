package com.ShinKaruma.conciergerie.database;

import androidx.room.Embedded;
import androidx.room.Relation;

import java.util.List;

public class AppartementWithLocations {
    @Embedded
    public AppartementEntity appartement;

    @Relation(parentColumn = "id", entityColumn = "appartement_id")
    public List<LocationEntity> locations;
}
