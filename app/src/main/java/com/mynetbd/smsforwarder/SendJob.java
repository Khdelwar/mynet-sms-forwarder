package com.mynetbd.smsforwarder;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class SendJob extends JobService {
    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            boolean waiting = false;
            try {
                Forwarder.catchUp(this);
                waiting = Forwarder.flush(this);
            } finally {
                KeepAliveService.refresh(this);
                boolean periodic = Forwarder.isPeriodic(params.getJobId());
                if (periodic && waiting) Forwarder.scheduleSend(this);
                jobFinished(params, waiting && !periodic);
            }
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}
