package io.nebulosa.smsbymail;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** A run of the queue: when there is network, every hour, or when the inbox changed. */
public final class SendJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        KeepService.start(this);
        Work.watchInbox(this);
        Sender.run(this, () -> jobFinished(params, false));
        return true;
    }

    /** The mail in flight is left to end by itself: cut off, it could go out twice. */
    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
