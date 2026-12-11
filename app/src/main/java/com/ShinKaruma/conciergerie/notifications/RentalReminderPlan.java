package com.ShinKaruma.conciergerie.notifications;

import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class RentalReminderPlan {
    static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    static final LocalTime DELIVERY_TIME = LocalTime.of(9, 0);

    private RentalReminderPlan() {
    }

    static List<Reminder> dueOn(LocalDate today, List<PlanningDaySummary> planning) {
        Map<String, Reminder> due = new LinkedHashMap<>();
        for (PlanningDaySummary day : planning) {
            for (PlanningDaySummary.Event event : day.events) {
                if (event.locationId == 0 || event.eventTimeMillis == null
                        || event.plannedServiceCount == null || event.plannedServiceCount < 0
                        || (!"ARRIVEE".equals(event.type) && !"DEPART".equals(event.type))) {
                    continue;
                }

                ZonedDateTime date = Instant.ofEpochMilli(event.eventTimeMillis).atZone(ZONE);
                long lead = ChronoUnit.DAYS.between(today, date.toLocalDate());
                if (lead == 5 || lead == 1) {
                    int identity = event.reminderIdentity == null ? event.locationId : event.reminderIdentity;
                    String key = identity + ":" + event.type + ":" + date.toLocalDate() + ":" + lead;
                    due.putIfAbsent(key, new Reminder(key, event, date, (int) lead));
                }
            }
        }
        return new ArrayList<>(due.values());
    }

    static final class Reminder {
        final String key;
        final PlanningDaySummary.Event event;
        final ZonedDateTime date;
        final int leadDays;

        Reminder(String key, PlanningDaySummary.Event event, ZonedDateTime date, int leadDays) {
            this.key = key;
            this.event = event;
            this.date = date;
            this.leadDays = leadDays;
        }
    }
}
