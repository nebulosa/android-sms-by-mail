package io.nebulosa.smsbymail;

import android.Manifest;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Health;
import io.nebulosa.smsbymail.core.Item;
import io.nebulosa.smsbymail.core.Setup;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;
import java.util.List;

/**
 * What is wrong, in words: on top of the list and, when a person is needed, in a notification. It
 * is only ever said on the phone, never by mail.
 */
final class Trouble {
    private static final String CHANNEL = "trouble";
    private static final int ID = 2;
    /** A server that is down for a moment is nobody's business. */
    private static final int SESSIONS = 4;
    /** Told: Android keeps the app from working while no screen of it is open. */
    private static final long RESTRICTED = 99;

    final int title;
    /** Null when the title says it all. */
    final String what;

    private Trouble(int title, String what) {
        this.title = title;
        this.what = what;
    }

    /** @param n how many SMS wait */
    static Trouble of(Context c, Health h, Stats stats, int n, Sim doubtful) {
        String wait = n == 0 ? "" : Words.count(c, R.plurals.waiting, n) + " ";
        switch (h) {
            case NO_SMS:
                return new Trouble(R.string.h_no_sms, Words.get(c, R.string.d_no_sms));
            case NO_PHONE:
                return new Trouble(R.string.h_no_phone, Words.get(c, R.string.d_no_phone));
            case UNREADABLE:
                return new Trouble(R.string.h_unreadable, Words.get(c, R.string.d_unreadable));
            case NO_ACCOUNT:
                return new Trouble(R.string.h_no_account, Words.get(c, R.string.d_no_account));
            case LOGIN:
                return new Trouble(R.string.h_login, Words.get(c, R.string.d_login)
                        + (n == 0 ? "" : " " + wait + Words.count(c, R.plurals.none_lost, n)));
            case NO_SIM:
                return new Trouble(R.string.h_no_sim, Words.get(c, R.string.d_no_sim));
            case OFFLINE:
                return new Trouble(R.string.h_offline,
                        wait + Words.count(c, R.plurals.d_offline, n));
            case SERVER:
                return new Trouble(R.string.h_server,
                        wait + Words.get(c, R.string.d_server, stats.lastError()));
            case REFUSED:
                return new Trouble(R.string.h_refused, Words.get(c, R.string.d_refused,
                        Words.get(c, R.string.row_failed)));
            case BLOCKED:
                return new Trouble(R.string.h_blocked,
                        Words.get(c, R.string.d_blocked, doubtful.name));
            case UNPROVED:
                return new Trouble(R.string.h_unproved,
                        Words.get(c, R.string.d_unproved, doubtful.name));
            case UNFINISHED:
                return new Trouble(R.string.todo_title, null);
            default:
                return new Trouble(R.string.h_fine, null);
        }
    }

    static boolean online(Context c) {
        ConnectivityManager net = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities can = net.getNetworkCapabilities(net.getActiveNetwork());
        return can != null && can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    static boolean refused(List<Item> items) {
        for (Item i : items) {
            for (Item.Delivery d : i.deliveries) {
                if (d.refused()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean has(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean mayTell(Context c) {
        return has(c, Manifest.permission.POST_NOTIFICATIONS);
    }

    /**
     * Says what needs a person, once for each thing, and takes it back when it is mended.
     *
     * @param config null when the settings cannot be read
     */
    static void tell(Context c, Engine e, Config config) throws IOException {
        boolean sms = has(c, Manifest.permission.RECEIVE_SMS);
        List<Sim> sims = Sims.present(c);
        if (Setup.of(sms, Sims.allowed(c), config, e.stats) != Setup.DONE) {
            return;
        }
        List<Item> pending = e.queue.pending();
        Health h = Health.of(sms, Sims.allowed(c), config, sims, e.stats, pending.size(),
                refused(pending), online(c), true);
        boolean person = h.tone == Health.Tone.BAD || h == Health.REFUSED || h == Health.BLOCKED
                || h == Health.SERVER && e.stats.get(Stats.FAILED_SESSIONS) >= SESSIONS;
        // A maker's manager does this too, and takes it back when a screen of the app opens.
        boolean restricted = !person
                && c.getSystemService(ActivityManager.class).isBackgroundRestricted();
        NotificationManager all = c.getSystemService(NotificationManager.class);
        long what = restricted ? RESTRICTED : !person ? 0 : h.ordinal() + 1
                + (h == Health.BLOCKED ? 100 * e.stats.get(Stats.LATE) : 0);
        if (what == e.stats.get(Stats.TOLD) || what != 0 && !mayTell(c)) {
            return;
        }
        if (what == 0) {
            all.cancel(ID);
        } else {
            Context said = Words.spoken(c);
            Trouble t = restricted
                    ? new Trouble(R.string.h_blocked, Words.get(said, R.string.d_restricted))
                    : of(said, h, e.stats, pending.size(), config == null ? null
                    : Arrivals.doubtful(e.stats, sims, config.rules));
            all.createNotificationChannel(new NotificationChannel(CHANNEL,
                    Words.get(said, R.string.trouble_channel),
                    NotificationManager.IMPORTANCE_HIGH));
            all.notify(ID, new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(Words.get(said, t.title)).setContentText(t.what)
                    .setStyle(new Notification.BigTextStyle().bigText(t.what))
                    .setCategory(Notification.CATEGORY_ERROR)
                    .setContentIntent(PendingIntent.getActivity(c, 0,
                            new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                    .build());
        }
        e.stats.set(Stats.TOLD, what);
    }
}
