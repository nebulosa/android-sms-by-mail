package io.nebulosa.smsbymail;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Router;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;
import java.util.TimeZone;

/** The state of the app in a few lines of English, to be copied and sent to who can help. */
final class Report {
    private Report() {}

    static String state(Context c, Screen.Snapshot s) {
        Config config = s.config;
        Stats stats = s.stats;
        StringBuilder b = new StringBuilder();
        b.append(c.getString(R.string.app_name)).append(' ').append(version(c)).append(", Android ")
                .append(Build.VERSION.RELEASE).append(" (").append(Build.VERSION.SDK_INT)
                .append("), ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append('\n');
        b.append("receive SMS: ").append(yes(s.sms)).append(", phone: ").append(yes(s.phone))
                .append(", battery exempt: ").append(yes(s.battery))
                .append(", never paused: ").append(yes(s.kept))
                .append(", network: ").append(yes(s.online)).append('\n');
        if (config == null) {
            b.append("settings: UNREADABLE\n");
        } else {
            b.append("sends by: ").append(!config.canSend() ? "not set up"
                    : config.host + ":" + config.port + " " + config.security)
                    .append('\n');
            for (Sim sim : s.sims) {
                Router.Decision d = Router.route(sim.subId, sim, config.rules);
                b.append("in slot ").append(sim.slot + 1).append(": subscription ")
                        .append(sim.subId)
                        .append(", ").append(sim.name).append(", ").append(sim.mccMnc).append(": ")
                        .append(d.verdict).append(", SMS reach the app: ")
                        .append(Arrivals.of(stats, sim.subId)).append('\n');
            }
            for (Rule r : config.rules) {
                b.append("rule: subscription ").append(r.subId).append(", ").append(r.label)
                        .append(", ").append(r.mccMnc).append(" ->");
                for (String to : r.to) {
                    b.append(' ').append(Format.mask(to));
                }
                b.append('\n');
            }
        }
        b.append("waiting: ").append(s.waiting()).append(", received: ")
                .append(stats.get(Stats.RECEIVED)).append(", mails sent: ")
                .append(stats.get(Stats.SENT)).append(", not forwarded: ")
                .append(stats.get(Stats.NOT_FORWARDED)).append(", damaged: ").append(s.damaged)
                .append(", connections closed badly: ").append(stats.get(Stats.BAD_GOODBYES))
                .append(", failed connections in a row: ")
                .append(stats.get(Stats.FAILED_SESSIONS)).append('\n');
        b.append("looks in the inbox: ").append(yes(s.inbox)).append(", found late: ")
                .append(stats.get(Stats.LATE)).append(", too old to send: ")
                .append(stats.get(Stats.LEFT_OUT)).append('\n');
        b.append("last error: ").append(stats.lastError().isEmpty() ? "none"
                : Format.date("MM-dd HH:mm:ss", stats.get(Stats.ERROR_AT), TimeZone.getDefault())
                        + " " + stats.lastError()).append('\n');
        return b.toString();
    }

    /** For the service: alive since when, and the last of everything, with nothing private. */
    static String numbers(Engine e, long since) {
        Stats s = e.stats;
        StringBuilder b = new StringBuilder("service alive since ").append(at(since));
        try {
            b.append("\nwaiting: ").append(e.queue.pending().size());
        } catch (IOException disk) {
            b.append("\nwaiting: ").append(disk.getClass().getSimpleName());
        }
        b.append("\nbefore the unlock: ").append(s.get(Stats.EARLY) == Stats.YES ? "on" : "off");
        b.append("\nlast mail: ").append(at(s.get(Stats.SENT_AT))).append("\nreceived: ")
                .append(s.get(Stats.RECEIVED)).append("\nfound late: ")
                .append(s.get(Stats.LATE));
        try {
            for (Rule r : e.settings.load().rules) {
                b.append("\nsubscription ").append(r.subId).append(": last SMS ")
                        .append(at(s.lastFrom(r.subId))).append(", ")
                        .append(Arrivals.of(s, r.subId));
            }
        } catch (SettingsStore.Unreadable u) {
            b.append("\nsettings: UNREADABLE");
        }
        return b.toString();
    }

    private static String at(long when) {
        return when == 0 ? "never"
                : Format.date("yyyy-MM-dd HH:mm:ss", when, TimeZone.getDefault());
    }

    static String version(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return p.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("this app is not installed?", e);
        }
    }

    private static String yes(boolean b) {
        return b ? "yes" : "NO";
    }
}
