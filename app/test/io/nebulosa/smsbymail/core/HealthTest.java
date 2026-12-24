package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class HealthTest {
    private static final String SERVER = "smtp.host=mail.example.com\nfrom=me@example.com";
    private final Config server = Config.parse(SERVER);
    private final Config ready = server
            .withRule(new Rule(3, "", "One", Arrays.asList("me@example.com")));
    private final List<Sim> sims = Collections.singletonList(new Sim(3, 0, "One", ""));
    private final Stats stats = new Stats(new File(AllTests.folder(), "stats"),
            ResTexts.english());

    public HealthTest() throws Exception {
        Arrivals.arrived(stats, 3, 1);
    }

    private Health of(Config c, int waiting, boolean refused, boolean online) {
        return Health.of(true, true, c, sims, stats, waiting, refused, online,
                true);
    }

    public void testFineWhenNothingIsWrong() {
        Check.same(Health.FINE, of(ready, 0, false, true));
        // One that just arrived is on its way: no trouble, and neither is a phone offline with
        // nothing to send.
        Check.same(Health.FINE, of(ready, 1, false, true));
        Check.same(Health.FINE, of(ready, 0, false, false));
    }

    public void testWhatStopsEverythingComesFirst() throws Exception {
        stats.sessionFailed(true, 5);
        Check.same(Health.NO_SMS, Health.of(false, false, null, sims, stats, 2, true, false,
                false));
        Check.same(Health.NO_PHONE, Health.of(true, false, null, sims, stats, 2, true, false,
                false));
        Check.same(Health.UNREADABLE, of(null, 2, true, false));
        Check.same(Health.NO_ACCOUNT, of(Config.EMPTY, 2, true, false));
        Check.same(Health.LOGIN, of(ready, 2, true, false));
        Check.same(Health.LOGIN, of(ready, 0, false, true));
    }

    public void testNoSimSwitchedOn() {
        Check.same(Health.NO_SIM, of(server, 0, false, true));
    }

    public void testASimThatIsNotInThePhoneIsNotOn() {
        // Someone changed the SIM: the assignment is still there, and nothing is forwarded.
        List<Sim> other = Collections.singletonList(new Sim(4, 0, "New", ""));
        Check.same(Health.NO_SIM, Health.of(true, true, ready, other, stats, 0, false, true,
                true));
        Check.same(Health.NO_SIM, Health.of(true, true, ready, Collections.emptyList(), stats, 0,
                false, true, true));
    }

    public void testSaysNoInternetOnlyWhenThereIsNone() throws Exception {
        Check.same(Health.OFFLINE, of(ready, 2, false, false));
        stats.sessionFailed(false, 5);
        Check.same(Health.OFFLINE, of(ready, 2, false, false));
        Check.same(Health.SERVER, of(ready, 2, false, true));
        // Nothing waits any more: the failure is history.
        Check.same(Health.FINE, of(ready, 0, false, true));
    }

    public void testARefusedMailIsNotHidden() {
        Check.same(Health.REFUSED, of(ready, 1, true, true));
    }

    public void testNotAllIsWellWhileAndroidMayStopIt() throws Exception {
        Check.same(Health.UNFINISHED, Health.of(true, true, ready, sims, stats, 0, false, true,
                false));
        // What is wrong now comes before what may go wrong.
        Check.same(Health.REFUSED, Health.of(true, true, ready, sims, stats, 1, true, true,
                false));
        Check.same(Health.NO_SIM, Health.of(true, true, server, sims, stats, 0, false, true,
                false));
    }

    public void testGreenIsEarnedByEachSim() throws Exception {
        Config both = ready.withRule(new Rule(5, "", "Two", Arrays.asList("b@example.com")));
        List<Sim> two = Arrays.asList(new Sim(3, 0, "One", ""), new Sim(5, 1, "Two", ""));
        // The first one works, and that hides nothing of the second.
        Check.same(Health.UNPROVED, Health.of(true, true, both, two, stats, 0, false, true, true));
        Arrivals.arrived(stats, 5, 10);
        Check.same(Health.FINE, Health.of(true, true, both, two, stats, 0, false, true, true));
        Arrivals.missed(stats, 5, 20);
        Arrivals.arrived(stats, 3, 30);
        Check.same(Health.BLOCKED, Health.of(true, true, both, two, stats, 0, false, true, true));
        Arrivals.arrived(stats, 5, 40);
        Check.same(Health.FINE, Health.of(true, true, both, two, stats, 0, false, true, true));
        Arrivals.missed(stats, 5, 50);
        // One that is off needs no proof.
        Check.same(Health.FINE, Health.of(true, true, ready, two, stats, 0, false, true, true));
    }

    public void testWhoHasToAct() {
        for (Health h : Health.values()) {
            boolean alone = h == Health.OFFLINE || h == Health.SERVER || h == Health.REFUSED
                    || h == Health.UNFINISHED
                    || h == Health.BLOCKED || h == Health.UNPROVED || h == Health.FINE;
            Check.same(alone ? h == Health.FINE ? Health.Tone.OK : Health.Tone.WARN
                    : Health.Tone.BAD, h.tone);
        }
    }
}
