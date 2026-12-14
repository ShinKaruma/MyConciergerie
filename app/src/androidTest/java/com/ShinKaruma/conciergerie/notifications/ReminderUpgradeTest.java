package com.ShinKaruma.conciergerie.notifications;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class ReminderUpgradeTest {
    @Test
    public void migrationRemovesLegacyNotificationsAndRetainsOneDayReminders() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(),
                    android.Manifest.permission.POST_NOTIFICATIONS);
        }
        var manager = context.getSystemService(NotificationManager.class);
        var receipts = context.getSharedPreferences("rental_reminder_receipts", Context.MODE_PRIVATE);
        receipts.edit().remove("first_j7_delivery_day").commit();
        LocalDate eventDay = LocalDate.now(RentalReminderPlan.ZONE).plusDays(1);
        String prefix = "rental_reminder:991:ARRIVEE:" + eventDay + ":";
        manager.createNotificationChannel(new NotificationChannel("rental_reminders", "Fixture",
                NotificationManager.IMPORTANCE_DEFAULT));
        var notification = new Notification.Builder(context, "rental_reminders")
                .setSmallIcon(R.drawable.ic_rental_reminder).setContentTitle("Fixture").build();
        try {
            manager.notify(prefix + "5", 0, notification);
            manager.notify(prefix + "1", 0, notification);
            assertTrue(waitForTags(manager, prefix, true, true));

            RentalReminders.prepareSchedule(context);
            assertTrue(waitForTags(manager, prefix, false, true));
            var event = new PlanningDaySummary.Event(991, "ARRIVEE", "Fixture", null, null,
                    eventDay.atStartOfDay(RentalReminderPlan.ZONE).toInstant().toEpochMilli(), 0);
            RentalReminders.cancelObsolete(context, List.of(new PlanningDaySummary(eventDay.toString(), List.of(event))));
            assertTrue(waitForTags(manager, prefix, false, true));
            RentalReminders.cancelObsolete(context, List.of());
            assertTrue(waitForTags(manager, prefix, false, false));
        } finally {
            manager.cancel(prefix + "5", 0);
            manager.cancel(prefix + "1", 0);
            receipts.edit().remove("first_j7_delivery_day").apply();
        }
    }

    private static boolean waitForTags(NotificationManager manager, String prefix, boolean five, boolean one) {
        long timeout = SystemClock.elapsedRealtime() + 3000;
        do {
            var active = Arrays.asList(manager.getActiveNotifications());
            boolean hasFive = active.stream().anyMatch(notification -> (prefix + "5").equals(notification.getTag()));
            boolean hasOne = active.stream().anyMatch(notification -> (prefix + "1").equals(notification.getTag()));
            if (hasFive == five && hasOne == one) return true;
            SystemClock.sleep(40);
        } while (SystemClock.elapsedRealtime() < timeout);
        return false;
    }
}
