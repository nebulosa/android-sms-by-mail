package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.List;
import java.util.TimeZone;

public final class JournalTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    public void testKeepsLinesInOrderAcrossProcesses() throws Exception {
        File f = new File(AllTests.folder(), "log");
        Check.same(0, new Journal(f).lines(5).size());
        new Journal(f).add("one\ntwo", 0, UTC);
        new Journal(f).add("three", 1000, UTC);
        Check.same(List.of("01-01 00:00:00 one two", "01-01 00:00:01 three"),
                new Journal(f).lines(5));
        Check.same(1, new Journal(f).lines(1).size());
    }

    public void testNeverGrowsWithoutEnd() throws Exception {
        File f = new File(AllTests.folder(), "log");
        Journal j = new Journal(f);
        String line = "x".repeat(1000);
        for (int i = 0; i < 200; i++) {
            j.add(i + line, 0, UTC);
        }
        Check.that(f.length() <= Journal.MAX_BYTES + 2000, "size " + f.length());
        Check.has(j.lines(1).get(0), "199x");
    }
}
