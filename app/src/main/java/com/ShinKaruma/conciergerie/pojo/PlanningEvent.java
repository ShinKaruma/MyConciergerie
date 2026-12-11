package com.ShinKaruma.conciergerie.pojo;

import java.util.Date;

public class PlanningEvent {

    private String type;

    private Location location;
    private Date date;
    private Integer nombreServicesPrevus;

    public Date getDate() {
        return date;
    }

    public Integer getNombreServicesPrevus() {
        return nombreServicesPrevus;
    }

    public PlanningEvent(String type, Location location) {
        this.type = type;
        this.location = location;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }
}
