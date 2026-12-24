package io.nebulosa.smsbymail;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Telephony;
import android.util.Log;

import io.nebulosa.smsbymail.core.Soon;
import io.nebulosa.smsbymail.core.Stats;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * Keeps the process alive. Some phones do not let an app start when an SMS comes, but they do tell
 * one that is running. It does nothing by itself: it listens, and holds no lock on the processor.
 */
public final class KeepService extends Service {
    private static final String CHANNEL = "keep";
    private static final int ID = 1;
    /** Of the log, for who looks from a computer. */
    private static final int LINES = 20;
    private static final long SETTLE_MS = 500;
    /** The one that runs, or null. */
    private static KeepService alive;
    private static String refused = "";

    private final SmsReceiver sms = new SmsReceiver("service");
    private ContentObserver inbox;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable look = this::lookEarly;
    private final Runnable changed = () -> {
        Sender.lookAgain(); // the run going on may have looked just before the change
        Sender.run(this, () -> {});
    };
    private final BroadcastReceiver unlocked = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            main.removeCallbacks(look);
            look.run();
        }
    };
    private Soon soon;
    private final Runnable beat = this::beat;
    private boolean early;
    private boolean listening;
    private long since;

    /** Starts it if the person agreed to what the app does. Nothing changes when it is there. */
    static void start(Context c) {
        if (Early.locked(c)) {
            if (alive == null && Early.on(c)) {
                try {
                    c.startForegroundService(new Intent(c, KeepService.class));
                } catch (IllegalStateException | SecurityException e) {
                    Log.w(Engine.TAG, "no service before the unlock: " + e);
                }
            }
            return;
        }
        Engine engine;
        try {
            engine = Engine.get(c);
        } catch (IOException e) {
            throw new IllegalStateException("no storage", e);
        }
        if (alive != null) {
            alive.work("the service goes on");
            return;
        }
        if (engine.stats.get(Stats.CONSENT_AT) == 0) {
            return;
        }
        try {
            c.startForegroundService(new Intent(c, KeepService.class));
        } catch (IllegalStateException | SecurityException e) {
            // Android allows it from an SMS, a restart and an open screen, and from anywhere once
            // the app may work in the background. The next trigger tries again.
            String why = e.getClass().getSimpleName();
            if (!why.equals(refused)) {
                engine.log("Android did not let the service start: " + why);
            }
            refused = why;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        try {
            startForeground(ID, notification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        } catch (IllegalStateException | SecurityException e) {
            Log.w(Engine.TAG, "the service could not stay: " + e);
            if (!Early.locked(this)) {
                engine().log("the service could not stay: " + e.getClass().getSimpleName());
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (alive == null) {
            alive = this;
            since = System.currentTimeMillis();
            soon = new Soon(Work.soon(this));
        }
        beat();
        if (Early.locked(this)) {
            early();
        } else {
            work(intent == null ? "the service is back, Android restarted it"
                    : "the service runs");
        }
        return Maker.refusesServices(this) ? START_NOT_STICKY : START_STICKY;
    }

    /** Whether it runs, which then puts the alarm of {@link Soon} off. */
    static boolean lives() {
        if (alive == null) {
            return false;
        }
        alive.beat();
        return true;
    }

    /** The person may have switched a SIM on, or the last one off. */
    static void changed() {
        if (alive != null) {
            alive.main.post(alive.beat);
        }
    }

    private void beat() {
        main.removeCallbacks(beat);
        long next = soon.beat(Soon.wanted(Maker.refusesServices(this), Work.exact(this),
                Early.locked(this) || forwards()));
        if (next != 0) {
            main.postDelayed(beat, next);
        }
    }

    private boolean forwards() {
        try {
            return !engine().settings.load().rules.isEmpty();
        } catch (SettingsStore.Unreadable e) {
            return true; // it was on, and whoever sends says what is wrong
        }
    }

    /** Before the first unlock. It ends by itself, also if nobody tells of the unlock. */
    private void early() {
        if (!early) {
            early = true;
            registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_UNLOCKED),
                    RECEIVER_NOT_EXPORTED);
            look.run();
        }
    }

    private void lookEarly() {
        if (Early.locked(this)) {
            Early.run(this, () -> {});
            main.postDelayed(look, Early.EVERY_MS);
        } else {
            work("the phone was unlocked, the service goes on");
            Sender.run(this, () -> {});
        }
    }

    private void endEarly() {
        if (early) {
            early = false;
            main.removeCallbacks(look);
            unregisterReceiver(unlocked);
        }
    }

    /** The files are open: listens to everything. Nothing changes when it did already. */
    private void work(String how) {
        endEarly();
        if (!listening) {
            listening = true;
            refused = "";
            engine().log(how);
            // Android tells the receiver of the manifest too; the second one is a repeat.
            registerReceiver(sms, new IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION),
                    android.Manifest.permission.BROADCAST_SMS, null, RECEIVER_EXPORTED);
            Work.arm(this);
        }
        watch();
    }

    /**
     * Listens to the inbox too, as soon as the app may: a phone that does not tell the app of an
     * SMS still writes it down.
     */
    private void watch() {
        if (inbox == null && Inbox.allowed(this)) {
            inbox = new ContentObserver(main) {
                @Override
                public void onChange(boolean self) {
                    // A message is written in several steps, and each one is told.
                    main.removeCallbacks(changed);
                    main.postDelayed(changed, SETTLE_MS);
                }
            };
            for (Uri u : new Uri[] {Telephony.Sms.CONTENT_URI, Telephony.Mms.CONTENT_URI,
                Telephony.MmsSms.CONTENT_URI}) {
                getContentResolver().registerContentObserver(u, true, inbox);
            }
            engine().log("listening to the inbox");
        }
    }

    /** The person let the app look in the inbox: from now on it is told of its changes. */
    static void inboxAllowed(Context c) {
        start(c);
    }

    private Notification notification() {
        NotificationManager all = getSystemService(NotificationManager.class);
        NotificationChannel quiet = new NotificationChannel(CHANNEL,
                Words.get(this, R.string.keep_channel), NotificationManager.IMPORTANCE_MIN);
        quiet.setShowBadge(false);
        all.createNotificationChannel(quiet);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Words.get(Words.spoken(this), R.string.keep_title))
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build();
    }

    private Engine engine() {
        try {
            return Engine.get(this);
        } catch (IOException e) {
            throw new IllegalStateException("no storage", e);
        }
    }

    @Override
    public void onDestroy() {
        if (alive == this) {
            alive = null;
            main.removeCallbacks(beat);
            soon.end();
            endEarly();
        }
        if (listening) {
            listening = false;
            unregisterReceiver(sms);
            engine().log("the service was stopped");
            Work.at(this, System.currentTimeMillis());
        }
        if (inbox != null) {
            getContentResolver().unregisterContentObserver(inbox);
            main.removeCallbacks(changed);
        }
        super.onDestroy();
    }

    /**
     * {@code adb shell dumpsys activity service io.nebulosa.smsbymail}: nothing private. To change
     * something from there, see {@link Door}.
     */
    @Override
    protected void dump(FileDescriptor to, PrintWriter out, String[] args) {
        if (Early.locked(this)) {
            Early.print(this, out);
            return;
        }
        out.println(Report.numbers(engine(), since));
        try {
            for (String line : engine().journal.lines(LINES)) {
                out.println(Early.masked(line));
            }
        } catch (IOException e) {
            out.println("log: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
