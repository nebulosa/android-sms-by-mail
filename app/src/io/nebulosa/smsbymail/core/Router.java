package io.nebulosa.smsbymail.core;

import java.util.List;

/**
 * Decides who gets a message, by the identity of the SIM it came through and nothing else. Every
 * doubt ends in "not forwarded": in a phone two people share, the messages of one must never
 * reach the mail of the other.
 */
public final class Router {
    /** Everything but FORWARD means that the message goes nowhere. */
    public enum Verdict {
        FORWARD,
        /** The system did not say which SIM received it. */
        UNIDENTIFIED,
        /** No rule for this SIM. */
        UNASSIGNED,
        /** A rule has this number, but it was made for a SIM of another carrier. */
        DIFFERENT_SIM
    }

    public static final class Decision {
        public final Verdict verdict;
        /** The rule to follow; null unless the verdict is FORWARD. */
        public final Rule rule;

        private Decision(Verdict verdict, Rule rule) {
            this.verdict = verdict;
            this.rule = rule;
        }
    }

    private Router() {}

    /** How many of these SIMs are forwarded. */
    public static int on(List<Sim> sims, List<Rule> rules) {
        int n = 0;
        for (Sim sim : sims) {
            if (route(sim.subId, sim, rules).rule != null) {
                n++;
            }
        }
        return n;
    }

    /** @param sim what the system says about that SIM now, or null when it says nothing */
    public static Decision route(int subId, Sim sim, List<Rule> rules) {
        if (subId < 0) {
            return new Decision(Verdict.UNIDENTIFIED, null);
        }
        for (Rule rule : rules) {
            if (rule.subId != subId || rule.to.isEmpty()) {
                continue;
            }
            if (sim != null && !sim.mccMnc.isEmpty() && !rule.mccMnc.isEmpty()
                    && !sim.mccMnc.equals(rule.mccMnc)) {
                return new Decision(Verdict.DIFFERENT_SIM, null);
            }
            return new Decision(Verdict.FORWARD, rule);
        }
        return new Decision(Verdict.UNASSIGNED, null);
    }
}
