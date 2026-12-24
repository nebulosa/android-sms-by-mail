package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ArrivalsTest {
    private final Stats stats = new Stats(new File(AllTests.folder(), "stats"),
            ResTexts.english());
    private final Rule one = new Rule(3, "", "One", Arrays.asList("a@example.com"));
    private final Rule two = new Rule(5, "", "Two", Arrays.asList("b@example.com"));
    private final List<Rule> none = Collections.emptyList();

    public ArrivalsTest() throws Exception {}

    public void testEachSimCountsFromTheMomentItIsSwitchedOn() throws Exception {
        Arrivals.follow(stats, none, Arrays.asList(one), 0, 100);
        Arrivals.follow(stats, Arrays.asList(one), Arrays.asList(one, two), 50, 200);
        // Another address is not another start.
        Arrivals.follow(stats, Arrays.asList(one, two), Arrays.asList(
                new Rule(3, "", "One", Arrays.asList("c@example.com")), two), 50, 300);
        Check.same(100L, Arrivals.since(stats, 3));
        Check.same(200L, Arrivals.since(stats, 5));
    }

    public void testOffAndOnAgainStartsAgain() throws Exception {
        Arrivals.follow(stats, none, Arrays.asList(one, two), 0, 100);
        Arrivals.follow(stats, Arrays.asList(one, two), Arrays.asList(two), 0, 200);
        Check.same(0L, Arrivals.since(stats, 3));
        Arrivals.follow(stats, Arrays.asList(two), Arrays.asList(two, one), 0, 300);
        Check.same(300L, Arrivals.since(stats, 3));
        Check.same(100L, Arrivals.since(stats, 5));
    }

    public void testASimOfTheVersionBeforeCountsFromItsSettings() throws Exception {
        Arrivals.follow(stats, Arrays.asList(one), Arrays.asList(one), 70, 100);
        Check.same(70L, Arrivals.since(stats, 3));
        Arrivals.follow(stats, Arrays.asList(one), Arrays.asList(one), 90, 200);
        Check.same(70L, Arrivals.since(stats, 3));
    }

    public void testTheBlockedSimIsNamedBeforeTheUnproved() throws Exception {
        List<Sim> sims = Arrays.asList(new Sim(3, 0, "One", ""), new Sim(5, 1, "Two", ""));
        List<Rule> rules = Arrays.asList(one, two);
        Check.same(3, Arrivals.doubtful(stats, sims, rules).subId);
        Arrivals.missed(stats, 5, 10);
        Check.same(5, Arrivals.doubtful(stats, sims, rules).subId);
        Arrivals.arrived(stats, 5, 20);
        Arrivals.arrived(stats, 3, 20);
        Check.that(Arrivals.doubtful(stats, sims, rules) == null, "both are proved");
        Check.same(Arrivals.Proof.SEEN, Arrivals.of(stats, 3));
    }
}
