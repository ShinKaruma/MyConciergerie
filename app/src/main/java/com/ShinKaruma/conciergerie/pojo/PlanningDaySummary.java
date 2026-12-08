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
        public final String type;
        public final String appartementName;
        public final String tenantName;

        public Event(String type, String appartementName, String tenantName) {
            this.type = type;
            this.appartementName = appartementName;
            this.tenantName = tenantName;
        }
    }
}
