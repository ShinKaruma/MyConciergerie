package com.ShinKaruma.conciergerie.adders;

public final class LocationServiceRequest {
    private final int locationId;
    private final int serviceId;
    private final int quantite;

    public LocationServiceRequest(int locationId, int serviceId, int quantite) {
        this.locationId = locationId;
        this.serviceId = serviceId;
        this.quantite = quantite;
    }
}
