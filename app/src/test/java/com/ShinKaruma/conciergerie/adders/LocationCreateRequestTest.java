package com.ShinKaruma.conciergerie.adders;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.Test;
import java.time.Instant;
import static org.junit.Assert.*;

public class LocationCreateRequestTest {
    private final Instant arrival = Instant.parse("2026-12-11T13:00:00Z");
    private final Instant departure = Instant.parse("2026-12-13T10:00:00Z");
    private final Gson gson = new Gson();

    @Test
    public void optionalTenantIsOmittedWhenEmpty() {
        JsonObject json = gson.toJsonTree(new LocationCreateRequest(42, arrival, departure, "", " ", "")).getAsJsonObject();
        assertEquals(42, json.get("appartementId").getAsInt());
        assertEquals("2026-12-11T13:00:00Z", json.get("dateDebut").getAsString());
        assertEquals("2026-12-13T10:00:00Z", json.get("dateFin").getAsString());
        assertFalse(json.has("locataire"));
    }

    @Test
    public void newTenantContainsOnlyTheThreeEnteredFields() {
        JsonObject json = gson.toJsonTree(new LocationCreateRequest(42, arrival, departure, " Nom ", "Test", "01")).getAsJsonObject();
        JsonObject tenant = json.getAsJsonObject("locataire");
        assertEquals(3, tenant.size());
        assertEquals("Nom", tenant.get("nom").getAsString());
        assertFalse(tenant.has("id"));
    }
}
