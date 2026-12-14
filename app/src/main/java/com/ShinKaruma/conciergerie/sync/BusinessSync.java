package com.ShinKaruma.conciergerie.sync;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.ShinKaruma.conciergerie.network.RateLimitedException;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.ShinKaruma.conciergerie.network.APIClient;
import com.ShinKaruma.conciergerie.network.APIInterface;
import com.ShinKaruma.conciergerie.network.SessionManager;
import com.ShinKaruma.conciergerie.repository.BusinessSyncRepository;

import java.io.IOException;
import com.ShinKaruma.conciergerie.pojo.User;
import com.ShinKaruma.conciergerie.repository.OutboundSync;
import retrofit2.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import retrofit2.Call;

public final class BusinessSync {
    private static final int JOB_ID = 4020;
    public static final long FOREGROUND_INTERVAL = TimeUnit.MINUTES.toMillis(5);
    private static final long BACKGROUND_INTERVAL = TimeUnit.MINUTES.toMillis(15);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MutableLiveData<Boolean> ONLINE = new MutableLiveData<>();
    private static Run active;
    private static Foreground foreground;
    private static int foregroundScreens;
    private static Runnable retryWake;
    private static final long REQUEST_SPACING = 140L;

    private BusinessSync() {}

    public static LiveData<Boolean> connectivity() {
        return ONLINE;
    }

    public static boolean isOnline(Context context) {
        return context.getSystemService(ConnectivityManager.class).getActiveNetwork() != null;
    }

    public static void updateConnectivity(Context context) {
        ONLINE.postValue(isOnline(context));
    }

    // Protected activities enter and leave on the main thread.
    public static void enterForeground(Context context) {
        if (foregroundScreens++ == 0) {
            foreground = new Foreground(context.getApplicationContext());
            foreground.start();
        }
    }

    public static void leaveForeground() {
        if (--foregroundScreens == 0) {
            foreground.stop();
            foreground = null;
        }
    }

    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, BusinessSyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(BACKGROUND_INTERVAL)
                .setPersisted(true)
                .build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
            Log.w("BusinessSync", "Android could not schedule background synchronization");
        }
    }

    public static void cancelSchedule(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB_ID);
    }

    public static void request(Context context) {
        start(context, null);
    }

    public static synchronized void requestAfterWrite(Context context) {
        Run existing = active;
        if (start(context, null) && existing != null && active == existing) {
            existing.repeatAfterWrite = true;
        }
    }

    static synchronized boolean start(Context context, Runnable finished) {
        Context app = context.getApplicationContext();
        SessionManager sessions = SessionManager.getInstance(app);
        long generation = sessions.getSessionGeneration();
        if (!sessions.isSessionActive(generation)
                || app.getSystemService(ConnectivityManager.class).getActiveNetwork() == null) {
            return false;
        }
        Integer user = sessions.getCurrentUserId();
        if (user == null) return false;
        long remaining = retryPreferences(app).getLong("account_" + user, 0) - System.currentTimeMillis();
        if (remaining > 0) {
            queueWake(app, remaining);
            return false;
        }
        if (active == null || active.generation != generation || active.cancelled) {
            if (active != null) active.stop();
            Run run = new Run(app, sessions, generation);
            active = run;
            EXECUTOR.execute(run);
        }
        if (finished == null) {
            active.foregroundRequested = true;
        } else {
            active.finished.add(finished);
        }
        return true;
    }

    private static android.content.SharedPreferences retryPreferences(Context app) {
        return app.getSharedPreferences("business_retry", Context.MODE_PRIVATE);
    }

    private static synchronized void queueWake(Context app, long delay) {
        if (retryWake != null) MAIN.removeCallbacks(retryWake);
        retryWake = () -> request(app);
        MAIN.postDelayed(retryWake, Math.min(TimeUnit.DAYS.toMillis(1), Math.max(1000L, delay)));
    }

    private static void rememberLimit(Run run, RateLimitedException limit) {
        synchronized (run.session) {
            if (!run.session.isSessionActive(run.generation)) return;
            Integer id = run.session.getCurrentUserId();
            if (id == null) return;
            retryPreferences(run.context).edit().putLong("account_" + id, limit.retryAtMillis()).commit();
        }
        queueWake(run.context, limit.retryAtMillis() - System.currentTimeMillis());
    }

    static synchronized void detach(Runnable callback) {
        if (active == null) return;
        active.finished.remove(callback);
        if (active.finished.isEmpty() && !active.foregroundRequested) active.stop();
    }

    private static void complete(Run run) {
        List<Runnable> callbacks;
        synchronized (BusinessSync.class) {
            callbacks = new ArrayList<>(run.finished);
            if (active == run) {
                active = null;
                if (run.repeatAfterWrite && run.session.isSessionActive(run.generation)) {
                    request(run.context);
                }
            }
        }
        for (Runnable callback : callbacks) MAIN.post(callback);
    }

    private static final class Foreground extends ConnectivityManager.NetworkCallback implements Runnable {
        private final Context context;
        private final ConnectivityManager network;
        private boolean validated;

        Foreground(Context context) {
            this.context = context;
            this.network = context.getSystemService(ConnectivityManager.class);
        }

        void start() {
            network.registerDefaultNetworkCallback(this);
            run();
        }

        void stop() {
            network.unregisterNetworkCallback(this);
            MAIN.removeCallbacks(this);
        }

        @Override
        public void run() {
            onConnectionChanged();
            MAIN.postDelayed(this, FOREGROUND_INTERVAL);
        }

        @Override
        public void onAvailable(Network available) {
            validated = false;
            MAIN.post(this::onConnectionChanged);
        }

        @Override
        public void onLost(Network lost) {
            MAIN.post(() -> updateConnectivity(context));
        }

        @Override
        public void onCapabilitiesChanged(Network available, NetworkCapabilities capabilities) {
            boolean reachable = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            if (reachable && !validated) MAIN.post(this::onConnectionChanged);
            validated = reachable;
        }

        private void onConnectionChanged() {
            if (foreground != this) return;
            updateConnectivity(context);
            request(context);
        }
    }

    private static final class Run implements Runnable, BusinessSyncRepository.Reader, OutboundSync.Transport {
        final Context context;
        final SessionManager session;
        final long generation;
        final List<Runnable> finished = new ArrayList<>();
        boolean foregroundRequested;
        boolean repeatAfterWrite;
        volatile boolean cancelled;
        volatile Call<?> current;
        long nextRequestAt;

        Run(Context context, SessionManager session, long generation) {
            this.context = context;
            this.session = session;
            this.generation = generation;
        }

        @Override
        public void run() {
            try {
                checkActive();
                APIInterface api = APIClient.createApi(context);
                Response<User> verification = exchange(api.getMe());
                if (verification.errorBody() != null) verification.errorBody().close();
                if (verification.isSuccessful() && session.setCurrentUser(generation, verification.body())) {
                    BusinessSyncRepository repository = new BusinessSyncRepository(session, generation, api);
                    User user = verification.body();
                    int agency = user.getConciergerie() == null ? 0 : user.getConciergerie().getId();
                    repository.saveAccountScope(agency, "CONCIERGE".equals(user.getType()));
                    if ("1".equals(verification.headers().get("X-Offline-Write-Version"))) {
                        new OutboundSync(session, generation, api, agency).drain(this);
                    }
                    if ("1".equals(verification.headers().get("X-Offline-Write-Version"))) {
                        repository.refreshConflicts(this);
                    }
                    try {
                        new com.ShinKaruma.conciergerie.repository.DirectoryRepository(session, generation, api).refresh(this);
                    } catch (RateLimitedException limit) {
                        throw limit;
                    } catch (IOException error) {
                        if (!cancelled) Log.d("BusinessSync", "Directory synchronization did not complete");
                    }
                    repository.refresh(this);
                    synchronized (session) {
                        if (session.isSessionActive(generation) && !session.requiresOnlineVerification()) {
                            var planning = new com.ShinKaruma.conciergerie.repository.ScheduleRepository(session, generation, api)
                                    .readCachedPlanning();
                            com.ShinKaruma.conciergerie.notifications.RentalReminders.cancelObsolete(context, planning);
                        }
                    }
                }
            } catch (RateLimitedException limit) {
                if (!cancelled) rememberLimit(this, limit);
            } catch (IOException | RuntimeException error) {
                // Leave the last complete sync in Room after a temporary failure.
                if (!cancelled) Log.d("BusinessSync", "Synchronization did not complete");
            } finally {
                complete(this);
            }
        }

        @Override
        public <T> T read(Call<T> call) throws IOException {
            Response<T> response = exchange(call);
            if (response.errorBody() != null) response.errorBody().close();
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("Synchronization request failed: HTTP " + response.code());
            }
            return response.body();
        }

        @Override
        public <T> Response<T> exchange(Call<T> call) throws IOException {
            current = call;
            try {
                checkActive();
                long wait = nextRequestAt - SystemClock.elapsedRealtime();
                if (wait > 0) {
                    try {
                        // Only the dedicated sync worker paces the batch. OkHttp never waits here.
                        Thread.sleep(wait);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Synchronization interrupted", error);
                    }
                }
                checkActive();
                nextRequestAt = SystemClock.elapsedRealtime() + REQUEST_SPACING;
                call.timeout().timeout(20, TimeUnit.SECONDS);
                Response<T> response = call.execute();
                if (cancelled || !session.isSessionActive(generation)) {
                    if (response.errorBody() != null) response.errorBody().close();
                    checkActive();
                }
                if (response.code() == 429) {
                    if (response.errorBody() != null) response.errorBody().close();
                    throw RateLimitedException.from(response.headers().get("Retry-After"), 1);
                }
                return response;
            } finally {
                current = null;
            }
        }

        void stop() {
            cancelled = true;
            Call<?> call = current;
            if (call != null) call.cancel();
        }

        void checkActive() throws IOException {
            if (cancelled || !session.isSessionActive(generation)) {
                throw new IOException("Synchronization is no longer active");
            }
        }
    }
}
