package com.ShinKaruma.conciergerie.adders;

import java.math.BigDecimal;

public final class PrestationActionRequest {
    private final Integer dureeReelle;
    private final Integer montantPersonnalise;

    public PrestationActionRequest(Integer minutes, Integer cents) {
        dureeReelle = minutes;
        montantPersonnalise = cents;
    }

    public static int minutes(String value) {
        if (!value.matches("[0-9]+")) throw new IllegalArgumentException("Invalid duration");
        return Integer.parseInt(value);
    }

    public static int cents(String value) {
        if (!value.matches("[0-9]+(?:[.,][0-9]{1,2})?")) throw new IllegalArgumentException("Invalid amount");
        return new BigDecimal(value.replace(',', '.')).movePointRight(2).intValueExact();
    }
}
