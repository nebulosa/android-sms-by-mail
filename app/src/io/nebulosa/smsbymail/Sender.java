package io.nebulosa.smsbymail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Courier;
import io.nebulosa.smsbymail.core.Missed;
import io.nebulosa.smsbymail.core.Msg;
import io.nebulosa.smsbymail.core.SmtpTransport;
import io.nebulosa.smsbymail.core.Stats;
import io.nebulosa.smsbymail.core.Texts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import javax.net.ssl.SSLSocketFactory;

/** Runs the passes over the queue in a thread, one at a time in the whole process. */
final class Sender {
    static final int TIMEOUT_MS = 30 * 1000;
    private static final long AFTER_A_FAULT_MS = 30 * 60 * 1000L;
    /** A receiver has 10 seconds before Android calls it stuck. */
    private static final long RECEIVER_MS = 8 * 1000L;

    private static final Object LOCK = new Object();
    private static boolean running;
    private static boolean again;
    /** What to do when the current run ends. */
    private static final List<Runnable> endings = new ArrayList<>();

    private Sender() {}

    /** True when a run is going on; it will look at the queue once more before it ends. */
    static boolean lookAgain() {
        synchronized (LOCK) {
            again |= running;
            return running;
        }
    }

    /**
     * Starts a run, or joins the one going on; ending is called from its thread. Joining asks for
     * nothing more: whoever stored a message told {@link #lookAgain} by way of {@link Work#now}.
     */
    static void run(Context c, Runnable ending) {
        synchronized (LOCK) {
            endings.add(ending);
            if (running) {
                return;
            }
            running = true;
            again = false;
        }
        Context app = c.getApplicationContext();
        new Thread(() -> passes(app), "send").start();
    }

    /**
     * Sends from inside a broadcast. Android runs no jobs at all, or a few a day, for an app that
     * nobody opens; the broadcast of an SMS or of an alarm comes with a few seconds of network
     * even then. What does not fit in them is left to the send job.
     */
    static void runFrom(BroadcastReceiver receiver, Context c) {
        run(c, hold(receiver));
    }

    /** Keeps the broadcast open; what comes back ends it, and so does the time. */
    static Runnable hold(BroadcastReceiver receiver) {
        BroadcastReceiver.PendingResult result = receiver.goAsync();
        boolean[] finished = {false};
        Runnable finish = () -> {
            synchronized (finished) {
                if (!finished[0]) {
                    finished[0] = true;
                    result.finish();
                }
            }
        };
        new Handler(Looper.getMainLooper()).postDelayed(finish, RECEIVER_MS);
        return finish;
    }

    private static void passes(Context c) {
        while (true) {
            pass(c);
            synchronized (LOCK) {
                if (!again) {
                    running = false;
                    endings.forEach(Runnable::run);
                    endings.clear();
                    return;
                }
                again = false;
            }
        }
    }

    static SmtpTransport transport(Config config, Texts texts, int timeoutMs) {
        return new SmtpTransport(config, (SSLSocketFactory) SSLSocketFactory.getDefault(),
                timeoutMs, texts);
    }

    private static void pass(Context c) {
        long start = System.currentTimeMillis();
        long next = start + AFTER_A_FAULT_MS;
        try {
            Engine engine = Engine.get(c);
            if (engine.stats.waitsForConsent()) {
                return; // the consent starts everything
            }
            try {
                Early.merge(c, engine);
                Config config = engine.settings.load();
                boolean fresh = false;
                try {
                    fresh = Inbox.look(c, engine, config);
                } catch (IOException | RuntimeException e) {
                    // The inbox belongs to another app: its trouble must not stop the mails.
                    engine.report(Msg.err_inbox, e);
                }
                try {
                    fresh |= ChatStore.look(c, engine, config);
                } catch (IOException | RuntimeException e) {
                    engine.report(Msg.err_inbox, e);
                }
                next = new Courier(engine.queue, engine.stats,
                        transport(config, engine.texts, TIMEOUT_MS), config,
                        TimeZone.getDefault(), engine.texts,
                        SystemClock::elapsedRealtime).pass(start);
                if (fresh) {
                    long soon = Missed.FRESH_MS + 1000;
                    next = next == 0 ? start + soon : Math.min(next, start + soon);
                    new Handler(Looper.getMainLooper()).postDelayed(() -> run(c, () -> {}), soon);
                }
                String error = engine.stats.get(Stats.ERROR_AT) >= start
                        ? ", error: " + engine.stats.lastError() : "";
                int waiting = engine.queue.pending().size();
                // An hourly look that finds nothing to do is not worth a line.
                if (waiting > 0 || !error.isEmpty() || engine.stats.get(Stats.SENT_AT) >= start) {
                    engine.log("send pass: " + waiting + " still waiting" + error);
                }
                Early.mirror(c, engine);
                Trouble.tell(c, engine, config);
            } catch (SettingsStore.Unreadable e) {
                engine.report(Msg.err_settings, e);
                Trouble.tell(c, engine, null);
            } catch (IOException | RuntimeException e) {
                // A fault of this app or of the disk. The queue is intact and the next pass
                // comes; a crash here would only put a dialog in front of whoever has the phone.
                engine.report(Msg.err_send, e);
            }
        } catch (IOException e) {
            Log.e(Engine.TAG, "no storage for the queue: " + e);
        }
        Work.at(c, next);
    }
}
