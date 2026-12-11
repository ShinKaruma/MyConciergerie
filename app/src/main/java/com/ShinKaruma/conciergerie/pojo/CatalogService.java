package com.ShinKaruma.conciergerie.pojo;

public final class CatalogService {
    private int id;
    private String nom;
    private boolean actif;
    private String description;
    private String typeTarification;
    private Integer tarif;
    private Integer dureeEstimee;

    public int getId() {
        return id;
    }

    public boolean isActif() {
        return actif;
    }

    public String getDescription() {
        return description;
    }

    public String getTypeTarification() {
        return typeTarification;
    }

    public Integer getTarif() {
        return tarif;
    }

    public Integer getDureeEstimee() {
        return dureeEstimee;
    }

    @Override
    public String toString() {
        return nom == null ? "" : nom;
    }
}
