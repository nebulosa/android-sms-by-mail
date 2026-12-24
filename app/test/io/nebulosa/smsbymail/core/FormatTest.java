package io.nebulosa.smsbymail.core;

import java.util.Arrays;
import java.util.TimeZone;

public final class FormatTest {
    private static final TimeZone ZONE = TimeZone.getTimeZone("Etc/GMT+6");
    private static final long AT = 1766437500000L; // 2025-12-22 15:05 there

    private final Texts en = ResTexts.english();
    private final Texts es = new ResTexts("values-es");

    public void testSubject() {
        Check.same("[SMS by Mail] SMS from +15555550100 - 12/22 PM 03:05",
                Format.subject("", "+15555550100", AT, ZONE, en));
        Check.same("[SMS by Mail] SMS de 12345 - 12/22 AM 12:05",
                Format.subject("", "12345", AT - 15 * 3600000L, ZONE, es));
    }

    public void testAReasonStandingAlone() {
        Check.same("El servidor contestó: no", Format.sentence("el servidor contestó: no"));
        Check.same("Único", Format.sentence("único"));
        Check.same("550 no such mailbox", Format.sentence("550 no such mailbox"));
        Check.same("", Format.sentence(""));
    }

    public void testSubjectOfOnesOwn() {
        Check.same("x BANK{date} y 12/22 PM 03:05 z",
                Format.subject("x {sender} y {date} z", "BANK{date}", AT, ZONE, en));
    }

    public void testBodyKeepsTheTextAsItCame() {
        String text = "100% %s C\u00f3digo 000000\nl\u00ednea 2";
        Check.same("From: BANK\n" + text, Format.body("BANK", text, en));
        Check.same("Remitente: BANK\n" + text, Format.body("BANK", text, es));
    }

    public void testMaskedAddress() {
        Check.same("s***@example.com", Format.mask("someone@example.com"));
        Check.same("", Format.mask(""));
    }

    public void testPartsAreJoinedInOrder() {
        Check.same("one two", Format.join(Arrays.asList("one ", null, "two")));
    }

    public void testMissingSenderIsSaid() {
        Check.same("unknown", Format.sender(null, en));
        Check.same("unknown", Format.sender("  ", en));
        Check.same("AB C", Format.sender("AB\r\nC", en));
    }

    public void testIdDependsOnTheSimAndEveryPart() {
        byte[][] pdus = {{1, 2}, {3}};
        String id = Format.id(1, Arrays.asList(pdus));
        Check.same(id, Format.id(1, Arrays.asList(pdus)));
        Check.that(id.matches("[0-9a-f]{40}"), id);
        Check.that(!id.equals(Format.id(2, Arrays.asList(pdus))), "another SIM");
        Check.that(!id.equals(Format.id(1, Arrays.asList(new byte[][] {{1}, {2, 3}}))),
                "other part borders");
    }
}
