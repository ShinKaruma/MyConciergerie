package com.ShinKaruma.conciergerie.adders;

import java.time.Instant;

public final class LocationDates {
    private final String dateDebut;
    private final String dateFin;

    public LocationDates(Instant start, Instant end) {
        dateDebut = start.toString();
        dateFin = end.toString();
    }
}
