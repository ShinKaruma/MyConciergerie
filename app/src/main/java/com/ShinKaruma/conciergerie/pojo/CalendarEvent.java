package com.ShinKaruma.conciergerie.pojo;

import android.graphics.Color;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;

public class CalendarEvent implements Serializable {
    public int id;
    public String start;
    public String end;
    public String appartementNom;
    @SerializedName(value = "proprietaireNom", alternate = {"proprietaireString"})
    public String proprietaireString;
    public String proprietaireColor;

    public int getDisplayColor() {
        if (proprietaireColor == null || proprietaireColor.isEmpty()) {
            return Color.GRAY;
        }
        try {
            return Color.parseColor(proprietaireColor);
        } catch (IllegalArgumentException error) {
            return Color.GRAY;
        }
    }

}
