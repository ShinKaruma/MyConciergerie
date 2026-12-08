package com.ShinKaruma.conciergerie.sync;

import android.app.job.JobParameters;
import android.app.job.JobService;

public final class BusinessSyncJob extends JobService {
    private Runnable completion;
    private JobParameters running;

    @Override
    public boolean onStartJob(JobParameters params) {
        running = params;
        completion = () -> {
            if (running != params) return;
            completion = null;
            running = null;
            jobFinished(params, false);
        };
        if (BusinessSync.start(this, completion)) return true;
        completion = null;
        running = null;
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        BusinessSync.detach(completion);
        completion = null;
        running = null;
        return true;
    }
}
