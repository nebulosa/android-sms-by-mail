package io.nebulosa.smsbymail.core;

import java.io.File;
import java.nio.file.Files;

public final class StatsTest {
    public void testSurviveANewProcess() throws Exception {
        File f = new File(AllTests.folder(), "stats");
        Stats s = new Stats(f, ResTexts.english());
        s.received(3, 100);
        s.sent(110);
        s.notForwarded(7, "Three", 120);
        s.error("x", 130);
        s.sessionFailed(false, 5);
        s.consented(140);
        Stats b = new Stats(f, ResTexts.english());
        Check.same(1L, b.get(Stats.RECEIVED));
        Check.same(1L, b.get(Stats.SENT));
        Check.same(1L, b.get(Stats.NOT_FORWARDED));
        Check.same(120L, b.get(Stats.NOT_FORWARDED_AT));
        Check.same("Three", b.lastNotForwarded());
        Check.same(140L, b.get(Stats.CONSENT_AT));
        Check.same("x", b.lastError());
        Check.same(130L, b.get(Stats.ERROR_AT));
        Check.same(100L, b.lastFrom(3));
        Check.same(1L, b.get(Stats.FAILED_SESSIONS));
    }

    public void testNothingGoesOutUntilASetupFromAComputerEnds() throws Exception {
        File f = new File(AllTests.folder(), "stats");
        Stats s = new Stats(f, ResTexts.english());
        Check.same(false, s.waitsForConsent()); // also when the counters of a phone at work are lost
        s.waitForConsent();
        Check.same(true, new Stats(f, ResTexts.english()).waitsForConsent());
        s.consented(140);
        Check.same(false, new Stats(f, ResTexts.english()).waitsForConsent());
        s.waitForConsent();
        Check.same(false, s.waitsForConsent());
    }

    public void testDamagedCountersStartAgainAndSaySo() throws Exception {
        File f = new File(AllTests.folder(), "stats");
        Files.write(f.toPath(), "received=abc\n".getBytes("UTF-8"));
        Stats s = new Stats(f, ResTexts.english());
        Check.same(0L, s.get(Stats.RECEIVED));
        Check.has(s.lastError(), "counters");
    }
}
