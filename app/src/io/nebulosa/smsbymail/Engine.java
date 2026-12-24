package io.nebulosa.smsbymail;

import android.content.Context;
import android.util.Log;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Journal;
import io.nebulosa.smsbymail.core.Msg;
import io.nebulosa.smsbymail.core.Queue;
import io.nebulosa.smsbymail.core.Stats;
import io.nebulosa.smsbymail.core.Texts;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.TimeZone;

/** The one set of files of the process. They stay out of backups and phone-to-phone copies. */
final class Engine {
    static final String TAG = "SmsByMail";
    private static Engine instance;

    private final Context app;
    final Queue queue;
    final Stats stats;
    final Journal journal;
    final SettingsStore settings;
    final Texts texts;

    private Engine(Context app) throws IOException {
        this.app = app;
        File dir = app.getNoBackupFilesDir();
        texts = (message, args) -> text(app, message, args);
        queue = new Queue(new File(dir, "queue"));
        stats = new Stats(new File(dir, "stats"), texts);
        journal = new Journal(new File(dir, "log"));
        settings = new SettingsStore(new File(dir, "settings"));
    }

    static synchronized Engine get(Context c) throws IOException {
        if (instance == null) {
            instance = new Engine(c.getApplicationContext());
        }
        return instance;
    }

    /** The core names its texts; they are the strings of the same name. */
    static String text(Context app, Msg message, Object... args) {
        int id = app.getResources().getIdentifier(message.name(), "string", app.getPackageName());
        return Words.get(Words.spoken(app), id, args);
    }

    void save(Config before, Config config) throws IOException, GeneralSecurityException {
        // First since when: a SIM that is on without it would be looked for from too early.
        Arrivals.follow(stats, before.rules, config.rules, settings.savedAt(),
                System.currentTimeMillis());
        settings.save(config);
        Early.mirror(app, this);
        KeepService.changed();
        log("settings saved, " + config.rules.size() + " SIM(s) assigned");
    }

    /** Writes one line in the log people can copy. Never message text, senders or passwords. */
    void log(String what) {
        try {
            journal.add(what, System.currentTimeMillis(), TimeZone.getDefault());
        } catch (IOException disk) {
            Log.e(TAG, "the log could not be written: " + disk);
        }
    }

    /** Puts an error where people see it: the screen. Never message text. */
    void report(Msg what, Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            // Only the class and the place: the message of an unknown exception could hold data.
            StackTraceElement[] at = t.getStackTrace();
            log(what + ": " + t.getClass().getName() + (at.length == 0 ? "" : " at " + at[0]));
        }
        try {
            stats.error(texts.get(what) + " (" + e.getClass().getSimpleName() + ")",
                    System.currentTimeMillis());
        } catch (IOException disk) {
            Log.e(TAG, "and it could not be written down: " + disk);
        }
    }
}
