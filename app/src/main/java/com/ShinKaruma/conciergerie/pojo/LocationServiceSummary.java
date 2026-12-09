package com.ShinKaruma.conciergerie.pojo;

import java.io.Serializable;

public final class LocationServiceSummary implements Serializable {
    private static final long serialVersionUID = 1L;

    private int id;
    private int revision;

    public int getRevision() {
        return revision;
    }
    private int quantite;
    private String nomServiceApplique;
    private String statut;
    private String typeTarificationApplique;
    private Integer montantTotal;
    private Integer dureeReelle;

    public int getId() {
        return id;
    }

    public int getQuantite() {
        return quantite;
    }

    public String getNomServiceApplique() {
        return nomServiceApplique;
    }

    public String getTypeTarificationApplique() {
        return typeTarificationApplique;
    }

    public Integer getMontantTotal() {
        return montantTotal;
    }

    public Integer getDureeReelle() {
        return dureeReelle;
    }

    public String getStatut() {
        return statut;
    }
}
