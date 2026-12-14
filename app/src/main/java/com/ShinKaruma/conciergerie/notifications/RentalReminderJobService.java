package com.ShinKaruma.conciergerie.notifications;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.pojo.PlanningDay;
import com.ShinKaruma.conciergerie.pojo.PlanningDaySummary;
import com.ShinKaruma.conciergerie.repository.ScheduleRepository;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import retrofit2.Call;
import retrofit2.Response;

public final class RentalReminderJobService extends JobService {
    private static final String TAG = "RentalReminderJob";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Check running;

    @Override
    public boolean onStartJob(JobParameters parameters) {
        RentalReminders.prepareSchedule(this);
        SessionManager session = SessionManager.getInstance(this);
        long generation = session.getSessionGeneration();
        Integer userId = session.getCurrentUserId();

        if (userId == null || userId != parameters.getExtras().getInt(RentalReminders.ACCOUNT)
                || !session.isSessionActive(generation) || !RentalReminders.canNotify(this)) {
            return false;
        }

        Check check = new Check(parameters, session, generation, userId);
        running = check;
        executor.execute(() -> {
            boolean retry;
            try {
                retry = !checkReminders(check);
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not read the rental reminder schedule");
                retry = true;
            }
            boolean shouldRetry = retry;
            main.post(() -> finish(check, shouldRetry));
        });
        return true;
    }

    private boolean checkReminders(Check check) {
        ZonedDateTime now = ZonedDateTime.now(RentalReminderPlan.ZONE);
        if (check.stopped || now.toLocalTime().isBefore(RentalReminderPlan.DELIVERY_TIME)) {
            return true;
        }

        APIInterface api = APIClient.createApi(getApplicationContext());
        ScheduleRepository repository = new ScheduleRepository(check.session, check.generation, api);
        Call<List<PlanningDay>> call = api.getPlanning();
        check.call = call;
        if (check.stopped) {
            call.cancel();
            return true;
        }
        call.timeout().timeout(12, TimeUnit.SECONDS);

        long revision = check.session.getWriteRevision();
        List<PlanningDaySummary> planning = null;
        try {
            Response<List<PlanningDay>> response = call.execute();
            if (response.code() == 401 || response.code() == 403 || check.stopped) {
                return true;
            }
            if (response.isSuccessful() && response.body() != null) {
                planning = repository.savePlanningForReminders(response.body(), revision);
            }
        } catch (IOException | RuntimeException error) {
            // Existing Room data remains available when synchronization fails.
        }
        if (planning == null && !check.stopped) {
            planning = repository.readCachedPlanning();
        }
        if (planning == null) {
            return false;
        }

        synchronized (check.session) {
            if (!check.stopped && check.session.isSessionActive(check.generation)
                    && !check.session.requiresOnlineVerification()) {
                ZonedDateTime deliveryTime = ZonedDateTime.now(RentalReminderPlan.ZONE);
                if (!deliveryTime.toLocalTime().isBefore(RentalReminderPlan.DELIVERY_TIME)) {
                    LocalDate today = deliveryTime.toLocalDate();
                    if (revision != check.session.getWriteRevision()) planning = repository.readCachedPlanning();
                    if (planning != null) {
                        RentalReminders.cancelObsolete(this, planning);
                        RentalReminders.post(this, check.userId, today, RentalReminderPlan.dueOn(today, planning));
                    }
                }
            }
        }
        return true;
    }

    private void finish(Check check, boolean retry) {
        if (running != check || check.stopped) {
            return;
        }

        running = null;
        synchronized (check.session) {
            boolean stillActive = check.session.isSessionActive(check.generation)
                    && RentalReminders.canNotify(this);
            jobFinished(check.parameters, retry && stillActive);
            if (stillActive && !retry) {
                ZonedDateTime now = ZonedDateTime.now(RentalReminderPlan.ZONE);
                LocalDate next = now.toLocalTime().isBefore(RentalReminderPlan.DELIVERY_TIME)
                        ? now.toLocalDate() : now.toLocalDate().plusDays(1);
                RentalReminders.schedule(this, check.userId, next);
            }
        }
    }

    @Override
    public boolean onStopJob(JobParameters parameters) {
        if (running == null) {
            return false;
        }

        Check check = running;
        running = null;
        check.stop();
        return check.session.isSessionActive(check.generation);
    }

    @Override
    public void onDestroy() {
        if (running != null) {
            running.stop();
            running = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private static final class Check {
        final JobParameters parameters;
        final SessionManager session;
        final long generation;
        final int userId;
        volatile boolean stopped;
        volatile Call<List<PlanningDay>> call;

        Check(JobParameters parameters, SessionManager session, long generation, int userId) {
            this.parameters = parameters;
            this.session = session;
            this.generation = generation;
            this.userId = userId;
        }

        void stop() {
            stopped = true;
            Call<?> active = call;
            if (active != null) {
                active.cancel();
            }
        }
    }
}
