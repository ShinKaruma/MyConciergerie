package com.ShinKaruma.conciergerie.pojo;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public final class LocationDetail {
    private int id;
    private int revision;

    public int getRevision() {
        return revision;
    }
    private Date dateDebut;
    private Date dateFin;
    private AppartementLabel appartement;
    private Locataire locataire;
    private List<LocationServiceSummary> services;

    public int getId() {
        return id;
    }

    public Date getDateDebut() {
        return dateDebut;
    }

    public Date getDateFin() {
        return dateFin;
    }

    public int getAppartementId() {
        return appartement == null ? 0 : appartement.id;
    }

    public String getAppartementNom() {
        return appartement == null ? null : appartement.nom;
    }

    public Locataire getLocataire() {
        return locataire;
    }

    public List<LocationServiceSummary> getServices() {
        return services;
    }

    public void addService(LocationServiceSummary service) {
        if (services == null) {
            services = new ArrayList<>();
        }
        services.removeIf(existing -> existing.getId() == service.getId());
        services.add(service);
    }

    private static final class AppartementLabel {
        private int id;
        private String nom;
    }
}
