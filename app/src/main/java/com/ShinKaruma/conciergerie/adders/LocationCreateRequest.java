package com.ShinKaruma.conciergerie.adders;

import java.time.Instant;

public final class LocationCreateRequest {
    private final int appartementId;
    private final String dateDebut;
    private final String dateFin;
    private final Tenant locataire;

    public LocationCreateRequest(int apartmentId, Instant arrival, Instant departure,
                                 String lastName, String firstName, String phone) {
        appartementId = apartmentId;
        dateDebut = arrival.toString();
        dateFin = departure.toString();
        String name = lastName.trim();
        String given = firstName.trim();
        String number = phone.trim();
        locataire = name.isEmpty() && given.isEmpty() && number.isEmpty() ? null : new Tenant(name, given, number);
    }

    private static final class Tenant {
        private final String nom;
        private final String prenom;
        private final String telephone;

        Tenant(String name, String firstName, String phone) {
            nom = name;
            prenom = firstName;
            telephone = phone;
        }
    }
}
