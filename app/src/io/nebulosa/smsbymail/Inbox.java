package io.nebulosa.smsbymail;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.Telephony.Sms;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Intake;
import io.nebulosa.smsbymail.core.Missed;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Compares the phone's inbox with what reached the app. The question names the SIMs that are on,
 * so nothing of the others is ever read; and a text is read only when its message is missing.
 */
final class Inbox {
    private static final String[] ROW = {Sms._ID, Sms.SUBSCRIPTION_ID, Sms.ADDRESS, Sms.DATE_SENT,
        Sms.DATE};

    private Inbox() {}

    static boolean granted(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Android gives this permission only when the app asks for it after a yes, or when someone gives
     * it by hand; a no in the app counts for more than either.
     */
    static boolean allowed(Context c) {
        try {
            return granted(c) && Engine.get(c).stats.get(Stats.INBOX) != Stats.NO;
        } catch (IOException e) {
            throw new IllegalStateException("no storage", e);
        }
    }

    /** @return true when some came just now and it is too early to tell */
    static boolean look(Context c, Engine engine, Config config) throws IOException {
        long now = System.currentTimeMillis();
        if (config.rules.isEmpty() || !allowed(c)) {
            return false;
        }
        // If that is not known, a SIM is on since the settings were saved.
        Arrivals.follow(engine.stats, config.rules, config.rules, engine.settings.savedAt(), now);
        List<Missed.Row> rows = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(Sms.Inbox.CONTENT_URI, ROW, sims(config)
                + " AND " + Sms.DATE + " >= " + Missed.from(engine.stats, config.rules, now),
                null, Sms.DATE)) {
            if (q == null) {
                engine.log("the phone did not show its inbox");
                return false;
            }
            while (q.moveToNext()) {
                rows.add(new Missed.Row(q.getLong(0), q.getInt(1),
                        Format.sender(q.getString(2), engine.texts), q.getLong(3), q.getLong(4)));
            }
        }
        Missed missed = new Missed(engine.stats, rows, engine.queue.all(), now);
        Intake intake = new Intake(engine.queue, engine.stats, engine.texts);
        for (Missed.Row r : missed.missing) {
            String text = text(c, r);
            if (text != null && intake.found(config, Sims.find(c, r.subId), r, text, now)) {
                if (!r.isLate(now) && !Screen.open()) {
                    Arrivals.arrived(engine.stats, r.subId, now);
                }
                engine.log("SMS found in the inbox, subscription " + r.subId + ": it came "
                        + (now - r.date) / 1000 + " s ago and the app was not told");
            }
        }
        if (!missed.tooOld.isEmpty()) {
            engine.log(missed.tooOld.size() + " SMS of the inbox are too old to send");
        }
        missed.settle(now);
        return missed.fresh;
    }

    static String sims(Config config) {
        StringBuilder b = new StringBuilder(Sms.SUBSCRIPTION_ID + " IN (");
        for (Rule r : config.rules) {
            b.append(b.charAt(b.length() - 1) == '(' ? "" : ",").append(r.subId);
        }
        return b.append(')').toString();
    }

    /** Null when it was deleted meanwhile. */
    private static String text(Context c, Missed.Row r) {
        try (Cursor q = c.getContentResolver().query(Sms.Inbox.CONTENT_URI, new String[] {Sms.BODY},
                Sms._ID + " = " + r.row + " AND " + Sms.SUBSCRIPTION_ID + " = " + r.subId, null,
                null)) {
            return q == null || !q.moveToFirst() ? null
                    : q.getString(0) == null ? "" : q.getString(0);
        }
    }
}
