package com.ShinKaruma.conciergerie.notifications;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PersistableBundle;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.ShinKaruma.conciergerie.LauncherActivity;
import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.network.SessionManager;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RentalReminders {
    static final int JOB_ID = 4015;
    static final String ACCOUNT = "account";
    private static final String TAG = "RentalReminders";
    private static final String CHANNEL = "rental_reminders";
    private static final String NOTIFICATION_TAG = "rental_reminder:";
    private static final String PREFERENCES = "rental_reminder_receipts";
    private static final String FIRST_EARLY_REMINDER_DAY = "first_j7_delivery_day";
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT);

    private RentalReminders() {
    }

    public static void ensureScheduled(Context context) {
        prepareSchedule(context);
        SessionManager session = SessionManager.getInstance(context);
        synchronized (session) {
            Integer userId = session.getCurrentUserId();
            if (userId == null || !canNotify(context)) {
                return;
            }
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            JobInfo pending = scheduler.getPendingJob(JOB_ID);
            if (pending == null || pending.getExtras().getInt(ACCOUNT) != userId) {
                schedule(context, userId, ZonedDateTime.now(RentalReminderPlan.ZONE).toLocalDate());
            }
        }
    }

    public static void onRentalChanged(Context context, int reminderId) {
        SessionManager session = SessionManager.getInstance(context);
        synchronized (session) {
            Integer userId = session.getCurrentUserId();
            if (userId == null || !canNotify(context)) return;
            if (reminderId != 0) {
                NotificationManager manager = context.getSystemService(NotificationManager.class);
                String identity = reminderId + ":";
                String prefix = NOTIFICATION_TAG + identity;
                // Retain same-day delivery receipts when a rental changes.
                for (StatusBarNotification notification : manager.getActiveNotifications()) {
                    if (notification.getTag() != null && notification.getTag().startsWith(prefix)) {
                        manager.cancel(notification.getTag(), notification.getId());
                    }
                }
            }
            schedule(context, userId, ZonedDateTime.now(RentalReminderPlan.ZONE).toLocalDate());
        }
    }

    static void schedule(Context context, int userId, LocalDate day) {
        ZonedDateTime now = ZonedDateTime.now(RentalReminderPlan.ZONE);
        ZonedDateTime target = day.atTime(RentalReminderPlan.DELIVERY_TIME).atZone(RentalReminderPlan.ZONE);
        long delay = Math.max(0, Duration.between(now, target).toMillis());
        PersistableBundle extras = new PersistableBundle();
        extras.putInt(ACCOUNT, userId);

        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, RentalReminderJobService.class))
                .setExtras(extras)
                .setPersisted(true)
                .setMinimumLatency(delay)
                .setOverrideDeadline(delay + Duration.ofHours(1).toMillis())
                .setBackoffCriteria(Duration.ofMinutes(30).toMillis(), JobInfo.BACKOFF_POLICY_LINEAR)
                .build();
        if (context.getSystemService(JobScheduler.class).schedule(job) != JobScheduler.RESULT_SUCCESS) {
            Log.w(TAG, "Android could not schedule the next rental reminder check");
        }
    }

    public static void cancel(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB_ID);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification notification : notifications.getActiveNotifications()) {
            String tag = notification.getTag();
            if (tag != null && tag.startsWith(NOTIFICATION_TAG)) {
                notifications.cancel(tag, notification.getId());
            }
        }
    }

    static synchronized LocalDate prepareSchedule(Context context) {
        SharedPreferences receipts = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        long firstDay = receipts.getLong(FIRST_EARLY_REMINDER_DAY, Long.MIN_VALUE);
        if (firstDay != Long.MIN_VALUE) return LocalDate.ofEpochDay(firstDay);

        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = notifications.getNotificationChannel(CHANNEL);
        if (channel != null) {
            channel.setDescription(context.getString(R.string.reminder_channel_description));
            notifications.createNotificationChannel(channel);
        }
        for (StatusBarNotification notification : notifications.getActiveNotifications()) {
            String tag = notification.getTag();
            if (tag != null && tag.startsWith(NOTIFICATION_TAG) && tag.endsWith(":5")) {
                notifications.cancel(tag, notification.getId());
            }
        }

        ZonedDateTime installed = ZonedDateTime.now(RentalReminderPlan.ZONE);
        try {
            long updated = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            if (updated > 0) installed = java.time.Instant.ofEpochMilli(updated).atZone(RentalReminderPlan.ZONE);
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // The current time is a conservative fallback.
        }
        LocalDate first = RentalReminderPlan.firstEarlyReminderDay(installed);
        receipts.edit().putLong(FIRST_EARLY_REMINDER_DAY, first.toEpochDay()).apply();
        return first;
    }

    public static void cancelObsolete(Context context,
                                      List<com.ShinKaruma.conciergerie.pojo.PlanningDaySummary> planning) {
        if (planning == null) return;
        LocalDate today = LocalDate.now(RentalReminderPlan.ZONE);
        Set<String> valid = RentalReminderPlan.validKeys(today, planning);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification notification : notifications.getActiveNotifications()) {
            String tag = notification.getTag();
            if (tag != null && tag.startsWith(NOTIFICATION_TAG) && !valid.contains(tag.substring(NOTIFICATION_TAG.length()))) {
                notifications.cancel(tag, notification.getId());
            }
        }
    }

    static boolean canNotify(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void post(Context context, int account, LocalDate today, List<RentalReminderPlan.Reminder> due) {
        if (due.isEmpty() || !canNotify(context)) {
            return;
        }

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                context.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.reminder_channel_description));
        manager.createNotificationChannel(channel);

        LocalDate firstEarlyReminderDay = prepareSchedule(context);
        SharedPreferences receipts = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String accountKey = "account_" + account;
        String dateKey = accountKey + "_date";
        String sentKey = accountKey + "_sent";
        String day = today.toString();
        Set<String> sent = new HashSet<>();
        if (day.equals(receipts.getString(dateKey, ""))) {
            sent.addAll(receipts.getStringSet(sentKey, java.util.Collections.emptySet()));
        }

        Intent open = new Intent(context, LauncherActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, JOB_ID, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Set<String> active = new HashSet<>();
        for (StatusBarNotification notification : manager.getActiveNotifications()) active.add(notification.getTag());
        for (RentalReminderPlan.Reminder reminder : due) {
            if (reminder.leadDays == RentalReminderPlan.EARLY_DAYS && today.isBefore(firstEarlyReminderDay)) continue;
            String tag = NOTIFICATION_TAG + reminder.key;
            boolean firstDelivery = sent.add(reminder.key);
            if (!firstDelivery && !active.contains(tag)) continue;

            try {
                manager.notify(tag, 0, build(context, tap, reminder));
            } catch (SecurityException error) {
                // Android may revoke permission after the initial check.
                return;
            }
            receipts.edit().putString(dateKey, day).putStringSet(sentKey, new HashSet<>(sent)).apply();
        }
    }

    private static Notification build(Context context, PendingIntent tap, RentalReminderPlan.Reminder reminder) {
        String title = context.getString("ARRIVEE".equals(reminder.event.type)
                ? R.string.reminder_arrival_title : R.string.reminder_departure_title, reminder.leadDays);
        String date = DATE_TIME.withLocale(context.getResources().getConfiguration().getLocales().get(0))
                .format(reminder.date);
        String address = reminder.event.address == null || reminder.event.address.isEmpty()
                ? context.getString(R.string.reminder_no_address) : reminder.event.address;
        String tenant = reminder.event.tenantName;
        int count = reminder.event.plannedServiceCount;
        String services = count == 0 ? context.getString(R.string.reminder_no_services)
                : context.getResources().getQuantityString(R.plurals.reminder_services, count, count);

        StringBuilder body = new StringBuilder(date).append('\n').append(address);
        if (tenant != null && !tenant.trim().isEmpty()) {
            body.append('\n').append(context.getString(R.string.reminder_tenant, tenant));
        }
        body.append('\n').append(services);

        return new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_rental_reminder)
                .setContentTitle(title)
                .setContentText(address + " · " + date)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(tap)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build();
    }
}
