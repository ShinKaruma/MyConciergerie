package com.ShinKaruma.conciergerie.pojo;

import java.util.List;

public final class AgencyDirectory {
    private AgencyDirectory() {}

    public record Agency(int id, String nom, String email, String telephone, Account compte) {}

    public record Account(int id, String nom, String prenom, String type, boolean peutInviter) {
        public boolean isConcierge() {
            return "CONCIERGE".equals(type);
        }
    }

    public record Contact(int id, String nom, String prenom, String email, String telephone,
                          String statut, Integer nombreAppartements, boolean activable) {}

    public record Page(List<Contact> concierges, List<Contact> proprietaires, boolean hasMore) {}

    public record Snapshot(String scope, long fetchedAt, Agency agency,
                           List<Contact> concierges, List<Contact> proprietaires) {}
}
