package com.ShinKaruma.conciergerie.notifications;

import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;

import org.junit.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class RentalReminderPlanTest {
    @Test
    public void sendsOnlyTheTwoRequestedCalendarDayReminders() {
        LocalDate today = LocalDate.of(2026, 12, 8);
        PlanningDaySummary.Event arrival = event(1, "ARRIVEE", "2026-12-09T09:00:00+01:00", 2);
        List<RentalReminderPlan.Reminder> reminders = RentalReminderPlan.dueOn(today, Collections.singletonList(
                new PlanningDaySummary("2026-12-09", Arrays.asList(
                        arrival, arrival,
                        event(1, "DEPART", "2026-12-15T10:00:00+01:00", 2),
                        event(2, "DEPART", "2026-12-13T10:00:00+01:00", 2),
                        event(2, "ARRIVEE", "2026-12-10T09:00:00+01:00", 0),
                        event(3, "DEPART", "2026-12-08T09:00:00+01:00", 1),
                        event(4, "ARRIVEE", "2026-12-09T09:00:00+01:00", null)))));
        assertEquals(2, reminders.size());
        assertEquals(1, reminders.get(0).leadDays);
        assertEquals(7, reminders.get(1).leadDays);
        assertTrue(reminders.get(0).key.contains("ARRIVEE"));
        assertTrue(reminders.get(1).key.contains("DEPART"));
    }

    @Test
    public void usesParisCalendarDatesAcrossOffsetChanges() {
        LocalDate today = LocalDate.of(2026, 3, 24);
        PlanningDaySummary.Event event = event(1, "ARRIVEE", "2026-03-30T22:30:00Z", 0);
        List<RentalReminderPlan.Reminder> reminders = RentalReminderPlan.dueOn(today, Collections.singletonList(
                new PlanningDaySummary("2026-03-30", Collections.singletonList(event))));
        assertEquals(1, reminders.size());
        assertEquals(7, reminders.get(0).leadDays);
        assertEquals(LocalDate.of(2026, 3, 31), reminders.get(0).date.toLocalDate());
    }

    @Test
    public void localAndReconciledRentalShareTheSameReminderIdentity() {
        LocalDate today = LocalDate.of(2026, 12, 8);
        var local = event(-3, "ARRIVEE", "2026-12-09T09:00:00+01:00", 2);
        var remote = event(411, "ARRIVEE", "2026-12-09T09:00:00+01:00", 2);
        remote.reminderIdentity = -3;
        var reminders = RentalReminderPlan.dueOn(today, List.of(
                new PlanningDaySummary("2026-12-09", List.of(local, remote))));
        assertEquals(1, reminders.size());
        assertTrue(reminders.get(0).key.startsWith("-3:"));
        assertTrue(RentalReminderPlan.dueOn(today, List.of()).isEmpty());
    }

    @Test
    public void schedulesNewLeadOnlyForFutureDeliverySlotsAfterUpgrade() {
        LocalDate day = LocalDate.of(2026, 12, 14);
        assertEquals(day, RentalReminderPlan.firstEarlyReminderDay(day.atTime(8, 59).atZone(RentalReminderPlan.ZONE)));
        assertEquals(day.plusDays(1), RentalReminderPlan.firstEarlyReminderDay(
                day.atTime(9, 1).atZone(RentalReminderPlan.ZONE)));
    }

    @Test
    public void keepsOneDayNotificationsForCurrentDatesAndReleasesStaleTags() {
        LocalDate day = LocalDate.of(2026, 12, 14);
        var moved = event(11, "DEPART", "2026-12-16T10:00:00+01:00", 0);
        moved.reminderIdentity = -4;
        var planning = List.of(new PlanningDaySummary("2026-12-16", List.of(moved,
                event(12, "ARRIVEE", "2026-12-13T10:00:00+01:00", 0))));
        var keys = RentalReminderPlan.validKeys(day, planning);
        assertEquals(java.util.Set.of("-4:DEPART:2026-12-16:7", "-4:DEPART:2026-12-16:1"), keys);
        assertTrue(RentalReminderPlan.dueOn(day, planning).isEmpty());
    }

    private static PlanningDaySummary.Event event(int id, String type, String timestamp, Integer count) {
        long millis = OffsetDateTime.parse(timestamp).toInstant().toEpochMilli();
        return new PlanningDaySummary.Event(id, type, "Test apartment", null, "5 Test street", millis, count);
    }
}
