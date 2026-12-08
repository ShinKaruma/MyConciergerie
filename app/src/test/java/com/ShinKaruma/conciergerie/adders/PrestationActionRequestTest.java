package com.ShinKaruma.conciergerie.adders;

import com.google.gson.Gson;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrestationActionRequestTest {
    @Test
    public void convertsExactCentsWithEitherDecimalSeparator() {
        assertEquals(1250, PrestationActionRequest.cents("12,50"));
        assertEquals(1250, PrestationActionRequest.cents("12.5"));
        assertEquals(1, PrestationActionRequest.cents("0.01"));
        assertEquals(0, PrestationActionRequest.cents("0"));
        assertThrows(IllegalArgumentException.class, () -> PrestationActionRequest.cents("12.345"));
        assertThrows(IllegalArgumentException.class, () -> PrestationActionRequest.cents("-2"));
        assertThrows(ArithmeticException.class, () -> PrestationActionRequest.cents("21474836.48"));
    }

    @Test
    public void serializesOnlyActionInputs() {
        Gson gson = new Gson();
        assertEquals("{}", gson.toJson(new PrestationActionRequest(null, null)));
        assertEquals("{\"dureeReelle\":45}", gson.toJson(new PrestationActionRequest(45, null)));
        assertEquals("{\"montantPersonnalise\":7210}", gson.toJson(new PrestationActionRequest(null, 7210)));
        assertEquals(45, PrestationActionRequest.minutes("45"));
        assertThrows(IllegalArgumentException.class, () -> PrestationActionRequest.minutes("1.5"));
    }
}
