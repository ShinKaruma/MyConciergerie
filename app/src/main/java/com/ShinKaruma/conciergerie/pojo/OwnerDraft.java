package com.ShinKaruma.conciergerie.pojo;

import java.util.Locale;

public record OwnerDraft(String nom, String prenom, String email, String telephone) {
    public OwnerDraft {
        nom = nom.trim();
        prenom = prenom.trim();
        email = email.trim().toLowerCase(Locale.ROOT);
        telephone = telephone.trim();
    }

    public Proprietaire toOwner(int id) {
        return new Proprietaire(id, new User(null, email, null, nom, prenom,
                "PROPRIETAIRE", telephone, null), "#6750A4");
    }
}
