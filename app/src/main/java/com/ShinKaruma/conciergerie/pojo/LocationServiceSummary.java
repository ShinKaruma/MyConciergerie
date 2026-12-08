package com.ShinKaruma.conciergerie.pojo;

import java.io.Serializable;

public final class LocationServiceSummary implements Serializable {
    private static final long serialVersionUID = 1L;

    private int id;
    private int quantite;
    private String nomServiceApplique;
    private String statut;

    public int getId() {
        return id;
    }

    public int getQuantite() {
        return quantite;
    }

    public String getNomServiceApplique() {
        return nomServiceApplique;
    }

    public String getStatut() {
        return statut;
    }
}
