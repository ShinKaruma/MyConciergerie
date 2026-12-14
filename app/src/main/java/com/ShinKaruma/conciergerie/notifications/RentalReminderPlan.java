package com.ShinKaruma.conciergerie.notifications;

import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class RentalReminderPlan {
    static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    static final LocalTime DELIVERY_TIME = LocalTime.of(9, 0);

    static final int EARLY_DAYS = 7;
    static final int NEXT_DAY = 1;

    private RentalReminderPlan() {
    }

    static LocalDate firstEarlyReminderDay(ZonedDateTime versionInstalledAt) {
        LocalDate day = versionInstalledAt.toLocalDate();
        return versionInstalledAt.toLocalTime().isAfter(DELIVERY_TIME) ? day.plusDays(1) : day;
    }

    static List<Reminder> dueOn(LocalDate today, List<PlanningDaySummary> planning) {
        Map<String, Reminder> due = new LinkedHashMap<>();
        for (PlanningDaySummary day : planning) {
            for (PlanningDaySummary.Event event : day.events) {
                if (!eligible(event)) continue;

                ZonedDateTime date = Instant.ofEpochMilli(event.eventTimeMillis).atZone(ZONE);
                long lead = ChronoUnit.DAYS.between(today, date.toLocalDate());
                if (lead == EARLY_DAYS || lead == NEXT_DAY) {
                    String key = key(event, date.toLocalDate(), (int) lead);
                    due.putIfAbsent(key, new Reminder(key, event, date, (int) lead));
                }
            }
        }
        return new ArrayList<>(due.values());
    }

    static Set<String> validKeys(LocalDate today, List<PlanningDaySummary> planning) {
        Set<String> keys = new HashSet<>();
        for (PlanningDaySummary day : planning) {
            for (PlanningDaySummary.Event event : day.events) {
                if (!eligible(event)) continue;
                LocalDate date = Instant.ofEpochMilli(event.eventTimeMillis).atZone(ZONE).toLocalDate();
                if (date.isBefore(today)) continue;
                keys.add(key(event, date, EARLY_DAYS));
                keys.add(key(event, date, NEXT_DAY));
            }
        }
        return keys;
    }

    private static boolean eligible(PlanningDaySummary.Event event) {
        return event.locationId != 0 && event.eventTimeMillis != null
                && event.plannedServiceCount != null && event.plannedServiceCount >= 0
                && ("ARRIVEE".equals(event.type) || "DEPART".equals(event.type));
    }

    private static String key(PlanningDaySummary.Event event, LocalDate date, int lead) {
        int identity = event.reminderIdentity == null ? event.locationId : event.reminderIdentity;
        return identity + ":" + event.type + ":" + date + ":" + lead;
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
