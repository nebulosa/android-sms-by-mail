package io.nebulosa.smsbymail.core;

import java.util.Objects;

/** The few assertions the tests need. */
final class Check {
    interface Body {
        void run() throws Exception;
    }

    private Check() {}

    static void that(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    static void same(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
        }
    }

    static void has(String text, String part) {
        that(text.contains(part), "<" + part + "> is missing in <" + text + ">");
    }

    static void hasNot(String text, String part) {
        that(!text.contains(part), "<" + part + "> must not be in <" + text + ">");
    }

    /** Runs body and returns the exception of that type it threw; any other outcome fails. */
    static <X extends Exception> X fails(Class<X> type, Body body) {
        try {
            body.run();
        } catch (Exception e) {
            if (type.isInstance(e)) {
                return type.cast(e);
            }
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + e, e);
        }
        throw new AssertionError("expected " + type.getSimpleName() + ", nothing was thrown");
    }
}
