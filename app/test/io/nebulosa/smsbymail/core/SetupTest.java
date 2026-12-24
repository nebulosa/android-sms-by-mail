package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.Arrays;

public final class SetupTest {
    private final Config account = Config.parse("smtp.host=mail.example.com\nfrom=me@example.com");
    private final Config ready = account.withRule(
            new Rule(3, "", "One", Arrays.asList("me@example.com")));
    private final File file = new File(AllTests.folder(), "stats");
    private Stats stats = new Stats(file, ResTexts.english());

    public SetupTest() throws Exception {}

    private Setup at(boolean sms, boolean phone, Config c) throws Exception {
        // Each look comes from a process that knows only the disk.
        stats = new Stats(file, ResTexts.english());
        return Setup.of(sms, phone, c, stats);
    }

    public void testOneQuestionAfterAnother() throws Exception {
        Check.same(Setup.CONSENT, at(false, false, Config.EMPTY));
        // Even with every permission given from outside, the explanation comes first.
        Check.same(Setup.CONSENT, at(true, true, ready));
        Setup.agreed(stats, Config.EMPTY, 5);
        Check.same(Setup.SMS, at(false, false, Config.EMPTY));
        Check.same(Setup.PHONE, at(true, false, Config.EMPTY));
        Check.same(Setup.INBOX, at(true, true, Config.EMPTY));
        stats.lookInInbox(false, 5); // no is an answer
        Check.same(Setup.NOTICES, at(true, true, Config.EMPTY));
        stats.set(Stats.NOTICES, 1);
        Check.same(Setup.ACCOUNT, at(true, true, Config.EMPTY));
        Check.same(Setup.SIMS, at(true, true, account));
        // A switched-on SIM does not end it: the test mail does.
        Check.same(Setup.SIMS, at(true, true, ready));
        stats.set(Stats.SETUP, Setup.STATE_TESTED);
        Check.same(Setup.TEST, at(true, true, ready));
        stats.set(Stats.SETUP, Setup.STATE_MAIL_CAME);
        Check.same(Setup.ARRIVAL, at(true, true, ready));
        stats.set(Stats.SETUP, Setup.STATE_DONE);
        Check.same(Setup.DONE, at(true, true, ready));
    }

    public void testOnceDoneItNeverComesBackByItself() throws Exception {
        Setup.agreed(stats, Config.EMPTY, 5);
        stats.set(Stats.SETUP, Setup.STATE_DONE);
        Check.same(Setup.DONE, at(false, false, Config.EMPTY));
        Check.same(Setup.DONE, at(true, true, null));
    }

    public void testCompleteSettingsAreAFinishedSetup() throws Exception {
        stats.consented(5);
        Check.same(Setup.DONE, at(true, true, ready));
        Check.same(Setup.DONE, at(true, true, null));
        Check.same(Setup.INBOX, at(true, true, Config.EMPTY));
    }

    public void testAgreeingAgainKeepsAFinishedSetup() throws Exception {
        // The counters were damaged and with them the consent; the settings are fine.
        Setup.agreed(stats, ready, 5);
        Check.same(Setup.DONE, at(true, true, ready));
    }

    public void testStepsAreCountedFromOneToFive() {
        Check.same(1, Setup.SMS.step);
        Check.same(1, Setup.PHONE.step);
        Check.same(2, Setup.ACCOUNT.step);
        Check.same(3, Setup.SIMS.step);
        Check.same(4, Setup.TEST.step);
        Check.same(5, Setup.ARRIVAL.step);
    }
}
