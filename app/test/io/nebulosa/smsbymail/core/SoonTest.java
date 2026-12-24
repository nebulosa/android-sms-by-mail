package io.nebulosa.smsbymail.core;

public final class SoonTest {
    /** A phone with one alarm, a clock and at most one process of the app. */
    private static final class Phone implements Soon.Alarm {
        long now;
        long alarm = -1;
        long tick = -1;
        Soon living;
        int starts;
        int rangWhileAlive;

        @Override
        public void in(long ms) {
            alarm = now + ms;
        }

        @Override
        public void cancel() {
            alarm = -1;
        }

        void start(boolean wanted) {
            starts++;
            living = new Soon(this);
            beat(wanted);
        }

        void beat(boolean wanted) {
            long next = living.beat(wanted);
            tick = next == 0 ? -1 : now + next;
        }

        void killed() {
            living = null;
            tick = -1;
        }

        void restarted() {
            killed();
            alarm = -1;
        }

        /** Suspended, the clock goes on and nothing runs: what is due comes on waking. */
        void suspended(long ms) {
            now += ms;
            tick = tick == -1 ? -1 : tick + ms;
        }

        void run(long ms) {
            for (long end = now + ms; now < end; now += 1000) {
                if (alarm != -1 && alarm <= now) {
                    alarm = -1;
                    if (living == null) {
                        start(true);
                    } else {
                        rangWhileAlive++;
                        beat(true);
                    }
                }
                if (tick != -1 && tick <= now) {
                    beat(true);
                }
            }
        }
    }

    public void testTheLivingServicePutsItOff() {
        Phone p = new Phone();
        p.start(true);
        p.run(60 * 60 * 1000L);
        is(0, p.rangWhileAlive);
        is(1, p.starts);
    }

    public void testKilledAtAnyMomentItIsBackWithinHalfAMinute() {
        for (long lived = 0; lived < 2 * Soon.EVERY_MS; lived += 1000) {
            Phone p = new Phone();
            p.start(true);
            p.run(lived);
            p.killed();
            p.run(Soon.AHEAD_MS + 1000);
            is(2, p.starts);
        }
    }

    public void testRingingWhileItLivesStartsNothing() {
        Phone p = new Phone();
        p.start(true);
        p.suspended(60 * 60 * 1000L);
        p.run(5 * 60 * 1000L);
        is(1, p.rangWhileAlive);
        is(1, p.starts);
    }

    public void testSwitchedOffItIsTakenAway() {
        Phone p = new Phone();
        p.start(true);
        p.beat(false);
        is(-1, p.alarm);
        is(-1, p.tick);
        p.killed();
        p.run(60 * 60 * 1000L);
        is(1, p.starts);
    }

    public void testStoppedOnPurposeItIsTakenAway() {
        Phone p = new Phone();
        p.start(true);
        p.living.end();
        is(-1, p.alarm);
    }

    public void testAfterARestartWhateverStartsTheServiceSetsIt() {
        Phone p = new Phone();
        p.start(true);
        p.restarted();
        p.run(60 * 1000L);
        is(1, p.starts);
        p.start(true); // the boot receiver, before the first unlock or after it
        p.killed();
        p.run(Soon.AHEAD_MS + 1000);
        is(3, p.starts);
    }

    public void testOnlyWhereNothingElseIsQuick() {
        is(true, Soon.wanted(true, true, true));
        is(false, Soon.wanted(false, true, true)); // Android restarts the service by itself
        is(false, Soon.wanted(true, false, true)); // rounded, it would come after the other one
        is(false, Soon.wanted(true, true, false)); // switched off
    }

    private static void is(Object want, Object got) {
        if (!want.toString().equals(got.toString())) {
            throw new AssertionError("wanted " + want + ", got " + got);
        }
    }
}
