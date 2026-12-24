package io.nebulosa.smsbymail;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Telephony;
import android.util.Log;

import io.nebulosa.smsbymail.core.Missed;
import io.nebulosa.smsbymail.core.Soon;

/**
 * When the queue is worked on, beside the moment an SMS arrives ({@link Sender#runFrom}). Each
 * trigger is for something the others cannot do: the send job starts as soon as there is network,
 * also in Doze; the alarm brings the time of a retry, also in Doze; the
 * hourly job is there in case the alarm was lost. Each of them also brings the service back.
 */
final class Work {
    private static final int JOB_SEND = 1;
    private static final int JOB_HOURLY = 2;
    private static final int JOB_INBOX = 3;
    static final String SOON = "soon";
    private static final long HOUR = 60 * 60 * 1000L;
    /**
     * The app never sleeps longer than this: whatever stopped it, it looks again. Android gives
     * the exact time to an app without battery limits, and rounds up for the others.
     */
    private static final long LONGEST = HOUR / 12;
    private static final long LONGEST_ROUNDED = HOUR / 4;

    private Work() {}

    /** Send what is waiting as soon as there is network. */
    static void now(Context c) {
        // Scheduling a job that is running stops it, perhaps in the middle of a mail, which
        // would then go out twice: a running one is asked to look again instead.
        if (Sender.lookAgain()) {
            return;
        }
        JobInfo.Builder job = new JobInfo.Builder(JOB_SEND, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true);
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (schedule(js, job.setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS) {
            return;
        }
        Log.w(Engine.TAG, "no quota for an expedited job, using a regular one");
        if (schedule(js, job.setExpedited(false).build()) != JobScheduler.RESULT_SUCCESS) {
            Log.e(Engine.TAG, "the system refused the send job, trying again in 5 minutes");
            at(c, System.currentTimeMillis() + HOUR / 12);
        }
    }

    /**
     * A phone that does not take a job must not stop the rest: the service, the alarm and the
     * receivers send without any.
     */
    private static int schedule(JobScheduler js, JobInfo job) {
        try {
            return js.schedule(job);
        } catch (IllegalArgumentException | IllegalStateException e) {
            Log.e(Engine.TAG, "the system did not take job " + job.getId() + ": " + e);
            return JobScheduler.RESULT_FAILURE;
        }
    }

    /** Sets every trigger up. Harmless when they are. */
    static void arm(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (Maker.refusesServices(c)) {
            js.cancel(JOB_HOURLY);
            js.cancel(JOB_INBOX);
        } else if (js.getPendingJob(JOB_HOURLY) == null) {
            schedule(js, new JobInfo.Builder(JOB_HOURLY, new ComponentName(c, SendJob.class))
                    .setPeriodic(HOUR)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build());
        }
        watchInbox(c);
        now(c);
    }

    /** Android itself starts the app when the inbox changes: one more way, beside the SMS. */
    static void watchInbox(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (!Inbox.allowed(c) || Maker.refusesServices(c) || js.getPendingJob(JOB_INBOX) != null) {
            return;
        }
        schedule(js, new JobInfo.Builder(JOB_INBOX, new ComponentName(c, SendJob.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(Telephony.Sms.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(Missed.FRESH_MS)
                .setTriggerContentMaxDelay(2 * Missed.FRESH_MS)
                .build());
    }

    /** The one of {@link Soon}: exact, and of the kind that does not wake the phone. */
    static Soon.Alarm soon(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 1, wake(c).setAction(SOON),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Soon.Alarm() {
            @Override
            public void in(long ms) {
                am.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + ms,
                        alarm);
            }

            @Override
            public void cancel() {
                am.cancel(alarm);
            }
        };
    }

    static boolean exact(Context c) {
        return c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    /**
     * To the receiver, never straight to the service, and also when a phone marked the app as
     * stopped: see Maker.refusesServices.
     */
    private static Intent wake(Context c) {
        return new Intent(c, AlarmReceiver.class).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
    }

    /** Come back at that time; 0 means that nothing is waiting for a time, and then it is soon. */
    static void at(Context c, long when) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent alarm = PendingIntent.getBroadcast(c, 0, wake(c),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        boolean exact = exact(c);
        long now = System.currentTimeMillis();
        // By the time since the start, so that a clock put back does not put it off.
        long in = exact ? LONGEST : LONGEST_ROUNDED;
        if (when != 0) {
            in = Math.max(0, Math.min(when - now, in));
        }
        long at = SystemClock.elapsedRealtime() + in;
        if (exact) {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm);
        }
    }
}
