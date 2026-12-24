package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.util.List;

/**
 * What is known of each SIM: since when it is forwarded, and whether its SMS really reach the app.
 * Every SIM has its own; one that works says nothing about the other.
 */
public final class Arrivals {
    public enum Proof {
        /** An SMS of this SIM reached the app while none of its screens was open. */
        SEEN,
        NEVER,
        /** The last one was found in the phone's inbox: the app was never told. */
        BLOCKED
    }

    private static final String SINCE = "since.";
    private static final String ARRIVED = "arrived.";
    private static final String MISSED = "missed.";

    private Arrivals() {}

    /**
     * A SIM counts from the moment it is switched on. Nothing older is ever looked for, nor what
     * came while it was off.
     *
     * @param known when the settings before these were saved, for a SIM of which nobody knows
     *     since when it is on
     */
    public static void follow(Stats stats, List<Rule> before, List<Rule> after, long known,
            long now) throws IOException {
        for (Rule r : after) {
            boolean was = has(before, r.subId);
            if (!was || stats.get(SINCE + r.subId) == 0) {
                stats.set(SINCE + r.subId, was && known > 0 ? known : now);
            }
        }
        for (Rule r : before) {
            if (!has(after, r.subId)) {
                stats.set(SINCE + r.subId, 0);
                stats.set(MISSED + r.subId, 0);
            }
        }
    }

    /** It was forwarded before by another copy of the app, until then. */
    public static void onSince(Stats stats, int subId, long since) throws IOException {
        stats.set(SINCE + subId, since);
    }

    private static boolean has(List<Rule> rules, int subId) {
        for (Rule r : rules) {
            if (r.subId == subId) {
                return true;
            }
        }
        return false;
    }

    /** 0 when nobody knows, and then nothing is to be looked for. */
    public static long since(Stats stats, int subId) {
        long since = stats.get(SINCE + subId);
        return since == 0 ? 0 : Math.max(since, stats.get(Stats.INBOX_SINCE));
    }

    /** The app got an SMS in time, told by Android or by the inbox, with no screen of it open. */
    public static void arrived(Stats stats, int subId, long now) throws IOException {
        stats.set(ARRIVED + subId, now);
    }

    static void missed(Stats stats, int subId, long now) throws IOException {
        stats.set(MISSED + subId, now);
    }

    public static Proof of(Stats stats, int subId) {
        long arrived = stats.get(ARRIVED + subId);
        return stats.get(MISSED + subId) > arrived ? Proof.BLOCKED
                : arrived > 0 ? Proof.SEEN : Proof.NEVER;
    }

    /** The SIM that is on and gives most to worry about, or null when all of them are proved. */
    public static Sim doubtful(Stats stats, List<Sim> sims, List<Rule> rules) {
        Sim never = null;
        for (Sim sim : sims) {
            if (Router.route(sim.subId, sim, rules).rule == null) {
                continue;
            }
            Proof p = of(stats, sim.subId);
            if (p == Proof.BLOCKED) {
                return sim;
            }
            never = p == Proof.NEVER && never == null ? sim : never;
        }
        return never;
    }
}
