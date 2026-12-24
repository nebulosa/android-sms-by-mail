package io.nebulosa.smsbymail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.os.UserManager;
import android.telephony.SmsMessage;
import android.util.Log;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Copy;
import io.nebulosa.smsbymail.core.Courier;
import io.nebulosa.smsbymail.core.Disk;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Item;
import io.nebulosa.smsbymail.core.Journal;
import io.nebulosa.smsbymail.core.Ledger;
import io.nebulosa.smsbymail.core.Router;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;
import io.nebulosa.smsbymail.core.Texts;
import io.nebulosa.smsbymail.core.Waiting;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import javax.crypto.AEADBadTagException;

/**
 * Sends before the phone is unlocked for the first time after a restart, if the person chose that.
 * Until then Android opens none of the app's files and announces no SMS; it keeps them in a table
 * that an app with leave to read SMS can see. A sealed copy of what sending needs lies where the
 * PIN does not protect it. The rest of the app does not run then: see {@link #locked}.
 */
final class Early {
    /** How often the table is looked at: nothing tells of a change in it. */
    static final long EVERY_MS = 10 * 1000L;
    private static final long ALARM_MS = 60 * 1000L;
    private static final Uri TABLE = Uri.parse("content://sms/raw");
    private static final String[] ROW = {"sub_id", "address", "reference_number", "count",
        "sequence", "destination_port", "pdu"};
    private static final Ledger.Seal SEAL = new Ledger.Seal() {
        @Override
        public byte[] close(byte[] plain) throws IOException {
            try {
                return SettingsStore.close(plain);
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
        }

        @Override
        public byte[] open(byte[] sealed) throws IOException {
            try {
                return SettingsStore.open(sealed);
            } catch (AEADBadTagException e) {
                throw new IllegalArgumentException(e);
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
        }
    };

    /** Held during a pass: whoever looks at what it did waits until the mail in flight is out. */
    private static final Object LOCK = new Object();
    private static Ledger ledger;
    private static Stats stats;
    private static String written;
    private static boolean running;
    /** What to do when the current run ends. */
    private static final List<Runnable> endings = new ArrayList<>();

    private Early() {}

    /** Whether the files of the app are still closed. */
    static boolean locked(Context c) {
        return !c.getSystemService(UserManager.class).isUserUnlocked();
    }

    private static File dir(Context c) {
        return new File(c.createDeviceProtectedStorageContext().getNoBackupFilesDir(), "early");
    }

    private static File copy(Context c) {
        return new File(dir(c), "copy");
    }

    /** Whether there is anything to do before the unlock. */
    static boolean on(Context c) {
        return copy(c).exists();
    }

    // ---- Before the unlock ----

    /** Whatever started the process. The alarm first, as in {@link App}. */
    static void start(Context c, String why) {
        if (!on(c)) {
            return;
        }
        Work.at(c, System.currentTimeMillis() + ALARM_MS);
        if (why != null) {
            log(c, "started by " + why + ", the phone is not unlocked yet");
        }
        KeepService.start(c);
    }

    static void runFrom(BroadcastReceiver receiver, Context c) {
        run(c, Sender.hold(receiver));
    }

    static void run(Context c, Runnable ending) {
        Context app = c.getApplicationContext();
        synchronized (Early.class) {
            endings.add(ending);
            if (running) {
                return;
            }
            running = true;
        }
        new Thread(() -> {
            long next = 0;
            try {
                synchronized (LOCK) {
                    next = locked(app) && on(app) ? pass(app) : 0;
                }
            } catch (IOException | RuntimeException | Config.BadConfig e) {
                log(app, "before the unlock: " + e.getClass().getName()
                        + (e.getStackTrace().length == 0 ? "" : " at " + e.getStackTrace()[0]));
            }
            if (locked(app) && on(app)) {
                long alarm = System.currentTimeMillis() + ALARM_MS;
                Work.at(app, next == 0 ? alarm : Math.min(next, alarm));
            }
            synchronized (Early.class) {
                running = false;
                endings.forEach(Runnable::run);
                endings.clear();
            }
        }, "early").start();
    }

    private static long pass(Context c) throws IOException, Config.BadConfig {
        long now = System.currentTimeMillis();
        Copy copy = Copy.read(new String(SEAL.open(Files.readAllBytes(copy(c).toPath())),
                StandardCharsets.UTF_8));
        Texts texts = (message, args) -> Engine.text(c, message, args);
        if (ledger == null) {
            ledger = new Ledger(new File(dir(c), "sent"), SEAL);
            stats = new Stats(null, texts);
        }
        for (List<Waiting.Part> parts : Waiting.whole(rows(c, copy.config))) {
            take(c, copy, parts, texts, now);
        }
        if (ledger.pending().isEmpty()) {
            return 0;
        }
        long next = new Courier(ledger, stats, Sender.transport(copy.config, texts,
                Sender.TIMEOUT_MS), copy.config, TimeZone.getDefault(), texts,
                SystemClock::elapsedRealtime).pass(now);
        log(c, "send pass before the unlock: " + ledger.pending().size() + " still waiting"
                + (stats.get(Stats.ERROR_AT) >= now ? ", error: " + stats.lastError() : ""));
        return next;
    }

    /** The question names the SIMs that are on, so nothing of the others is ever read. */
    private static List<Waiting.Part> rows(Context c, Config config) {
        List<Waiting.Part> rows = new ArrayList<>();
        StringBuilder sims = new StringBuilder();
        for (Rule r : config.rules) {
            sims.append(sims.length() == 0 ? "" : ",").append(r.subId);
        }
        if (sims.length() == 0) {
            return rows;
        }
        try (Cursor q = c.getContentResolver().query(TABLE, ROW, "deleted = 0 AND sub_id IN ("
                + sims + ")", null, "_id")) {
            while (q != null && q.moveToNext()) {
                rows.add(new Waiting.Part(q.getInt(0), q.getString(1), q.getInt(2), q.getInt(3),
                        q.getInt(4), q.getInt(5), Waiting.bytes(q.getString(6))));
            }
        }
        return rows;
    }

    private static void take(Context c, Copy copy, List<Waiting.Part> parts, Texts words, long now)
            throws IOException {
        int subId = parts.get(0).subId;
        String id = Waiting.id(subId, parts);
        if (copy.known.contains(id)) {
            return;
        }
        List<String> texts = new ArrayList<>();
        SmsMessage first = null;
        for (Waiting.Part p : parts) {
            SmsMessage m = SmsMessage.createFromPdu(p.pdu, p.format());
            if (m == null) {
                return;
            }
            first = first == null ? m : first;
            texts.add(m.getMessageBody());
        }
        Sim sim = Sims.find(c, subId);
        Router.Decision d = Router.route(subId, sim, copy.config.rules);
        long since = copy.since(subId);
        if (d.verdict != Router.Verdict.FORWARD || since == 0
                || first.getTimestampMillis() < since) {
            return;
        }
        ledger.text(id, Format.join(texts));
        if (ledger.add(Item.waiting(id, now, subId, d.rule,
                Format.sender(first.getOriginatingAddress(), words), Format.join(texts),
                first.getTimestampMillis()))) {
            log(c, "SMS waiting for the unlock, " + parts.size() + " part(s), subscription "
                    + subId + ": QUEUED");
        }
    }

    // ---- After it ----

    /**
     * What went out before the unlock goes to the queue, before anything is sent. It waits for the
     * mail in flight, so never from the main thread.
     */
    static void merge(Context c, Engine engine) throws IOException {
        File dir = dir(c);
        if (!dir.exists()) {
            return;
        }
        synchronized (LOCK) {
            Journal early = new Journal(new File(dir, "log"));
            for (String line : early.lines(200)) {
                engine.log("[" + line + "]");
            }
            Files.deleteIfExists(new File(dir, "log").toPath());
            Ledger l = ledger != null ? ledger : new Ledger(new File(dir, "sent"), SEAL);
            int n = l.mergeInto(engine.queue, engine.stats, System.currentTimeMillis());
            if (n > 0) {
                engine.log(n + " SMS had been sent before the unlock");
            }
        }
    }

    /** Keeps the copy as the settings are, or takes it away. */
    static void mirror(Context c, Engine engine) throws IOException {
        synchronized (LOCK) {
            if (engine.stats.get(Stats.EARLY) != Stats.YES || !Inbox.allowed(c)) {
                wipe(c);
                return;
            }
            String text;
            try {
                text = Copy.text(engine.settings.load(), engine.stats,
                        Ledger.known(engine.queue, System.currentTimeMillis()));
            } catch (SettingsStore.Unreadable e) {
                return; // said by whoever sends; the copy of before is still good
            }
            if (!text.equals(written) || !on(c)) {
                Files.createDirectories(dir(c).toPath());
                Disk.write(copy(c), SEAL.close(text.getBytes(StandardCharsets.UTF_8)));
                written = text;
            }
        }
    }

    /** From the screen or from a computer. */
    static void set(Context c, Engine engine, boolean on) throws IOException {
        merge(c, engine);
        engine.stats.set(Stats.EARLY, on ? Stats.YES : Stats.NO);
        mirror(c, engine);
        engine.log("sending before the unlock: " + (on(c) ? "on" : "off"));
    }

    private static void wipe(Context c) throws IOException {
        written = null;
        ledger = null;
        delete(dir(c));
    }

    private static void delete(File f) throws IOException {
        File[] in = f.listFiles();
        if (in != null) {
            for (File g : in) {
                delete(g);
            }
        }
        Files.deleteIfExists(f.toPath());
    }

    // ---- For whoever looks ----

    /** A server may name an address in its answer. */
    static String masked(String what) {
        return what.replaceAll("\\S+@\\S+", "(address)");
    }

    private static void log(Context c, String what) {
        try {
            new Journal(new File(dir(c), "log")).add(masked(what),
                    System.currentTimeMillis(), TimeZone.getDefault());
        } catch (IOException disk) {
            Log.e(Engine.TAG, "the log could not be written: " + disk);
        }
    }

    static void print(Context c, PrintWriter out) {
        out.println("the phone is not unlocked yet, sending before that: "
                + (on(c) ? "on" : "off"));
        try {
            for (String line : new Journal(new File(dir(c), "log")).lines(20)) {
                out.println(line);
            }
        } catch (IOException e) {
            out.println("log: " + e.getClass().getSimpleName());
        }
    }
}
