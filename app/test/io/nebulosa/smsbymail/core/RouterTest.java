package io.nebulosa.smsbymail.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class RouterTest {
    private final Rule owner = new Rule(3, "00101", "One", Arrays.asList("a@example.com"));
    private final Rule other = new Rule(5, "00102", "Two",
            Arrays.asList("b@example.com", "c@example.com"));
    private final List<Rule> rules = Arrays.asList(owner, other);

    public void testKnownSimGoesToItsOwnAddresses() {
        Router.Decision d = Router.route(5, new Sim(5, 0, "Two", "00102"), rules);
        Check.same(Router.Verdict.FORWARD, d.verdict);
        Check.same(Arrays.asList("b@example.com", "c@example.com"), d.rule.to);
    }

    public void testSlotNeverDecides() {
        for (int slot = 0; slot < 2; slot++) {
            Check.same(owner, Router.route(3, new Sim(3, slot, "One", "00101"), rules).rule);
        }
        // Another SIM of the same carrier in the slot the known one used to have.
        Router.Decision d = Router.route(4, new Sim(4, 0, "One", "00101"), rules);
        Check.same(Router.Verdict.UNASSIGNED, d.verdict);
        Check.same(null, d.rule);
    }

    public void testUnidentifiedSimIsNeverForwarded() {
        Check.same(Router.Verdict.UNIDENTIFIED, Router.route(-1, null, rules).verdict);
        // Not even by a rule that somehow holds the invalid number.
        Rule bad = new Rule(-1, "", "x", Arrays.asList("a@example.com"));
        Check.same(Router.Verdict.UNIDENTIFIED,
                Router.route(-1, null, Collections.singletonList(bad)).verdict);
    }

    public void testRuleWithoutAddressesForwardsNothing() {
        Rule empty = new Rule(3, "00101", "One", Collections.<String>emptyList());
        Check.same(Router.Verdict.UNASSIGNED,
                Router.route(3, null, Collections.singletonList(empty)).verdict);
    }

    public void testSameNumberOnAnotherCarrierIsAnotherSim() {
        // The system numbers its SIMs again if its telephony storage is erased.
        Router.Decision d = Router.route(3, new Sim(3, 0, "Three", "00103"), rules);
        Check.same(Router.Verdict.DIFFERENT_SIM, d.verdict);
        Check.same(null, d.rule);
    }

    public void testCarrierNotReadYetIsNoContradiction() {
        Check.same(Router.Verdict.FORWARD, Router.route(3, null, rules).verdict);
        Check.same(Router.Verdict.FORWARD,
                Router.route(3, new Sim(3, 0, "", ""), rules).verdict);
    }
}
