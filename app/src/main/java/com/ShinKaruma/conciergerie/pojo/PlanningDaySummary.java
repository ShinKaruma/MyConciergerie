package com.ShinKaruma.conciergerie.pojo;

import java.util.List;

public final class PlanningDaySummary {
    public final String date;
    public final List<Event> events;

    public PlanningDaySummary(String date, List<Event> events) {
        this.date = date;
        this.events = events;
    }

    public static final class Event {
        public final int locationId;
        public Integer reminderIdentity;
        public final String type;
        public final String appartementName;
        public final String tenantName;
        public final String address;
        public final Long eventTimeMillis;
        public final Integer plannedServiceCount;

        public Event(int locationId, String type, String appartementName, String tenantName,
                     String address, Long eventTimeMillis, Integer plannedServiceCount) {
            this.locationId = locationId;
            this.type = type;
            this.appartementName = appartementName;
            this.tenantName = tenantName;
            this.address = address;
            this.eventTimeMillis = eventTimeMillis;
            this.plannedServiceCount = plannedServiceCount;
        }
    }
}
