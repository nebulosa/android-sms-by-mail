package io.nebulosa.smsbymail.core;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextsTest {
    private final ResTexts en = new ResTexts("values");
    private final ResTexts es = new ResTexts("values-es");

    public void testBothLanguagesHaveEveryText() {
        java.util.Set<String> onlyEnglish = new java.util.TreeSet<>(en.strings.keySet());
        onlyEnglish.removeAll(es.strings.keySet());
        java.util.Set<String> onlySpanish = new java.util.TreeSet<>(es.strings.keySet());
        onlySpanish.removeAll(en.strings.keySet());
        Check.same("[] []", onlyEnglish + " " + onlySpanish);
        for (Msg m : Msg.values()) {
            Check.that(en.strings.containsKey(m.name()), "no text for " + m);
        }
    }

    public void testBothLanguagesFillTheSameGaps() {
        for (Map.Entry<String, String> e : en.strings.entrySet()) {
            if (e.getValue().length() > 0) {
                Check.same(e.getKey() + gaps(e.getValue()),
                        e.getKey() + gaps(es.strings.get(e.getKey())));
            }
        }
    }

    public void testNoTextIsEmptyOrLeftInTheOtherLanguage() {
        for (Map.Entry<String, String> e : en.strings.entrySet()) {
            String spanish = es.strings.get(e.getKey());
            Check.that(!e.getValue().isBlank() && !spanish.isBlank(), "empty: " + e.getKey());
            boolean same = e.getValue().equals(spanish);
            // The few that are the same word in both.
            Check.that(!same || java.util.Set.of("app_name", "no", "sim_n", "row_line")
                    .contains(e.getKey()), "not translated: " + e.getKey());
        }
    }

    public void testTheNameIsWrittenInOnePlace() throws Exception {
        String name = ResTexts.brand();
        for (ResTexts t : new ResTexts[] {en, es}) {
            for (Map.Entry<String, String> e : t.strings.entrySet()) {
                Check.that(e.getKey().equals("app_name") || !e.getValue().contains(name),
                        "the name is written inside " + e.getKey());
            }
        }
    }

    public void testTheLanguagesOnOfferAreTheOnesThereAre() throws Exception {
        java.util.Set<String> offered = new java.util.TreeSet<>();
        Matcher m = Pattern.compile("android:name=\"(\\w+)\"").matcher(new String(
                java.nio.file.Files.readAllBytes(new java.io.File(AllTests.res,
                        "xml/locales_config.xml").toPath()), "UTF-8"));
        while (m.find()) {
            offered.add(m.group(1));
        }
        java.util.Set<String> there = new java.util.TreeSet<>(java.util.List.of("en"));
        for (java.io.File f : AllTests.res.listFiles()) {
            if (f.getName().startsWith("values-") && new java.io.File(f, "strings.xml").exists()) {
                there.add(f.getName().substring(7));
            }
        }
        Check.same(there, offered);
    }

    private static String gaps(String text) {
        Matcher m = Pattern.compile("%\\d\\$[sd]|\\{\\w+\\}").matcher(text);
        java.util.TreeSet<String> found = new java.util.TreeSet<>();
        while (m.find()) {
            found.add(m.group());
        }
        return found.toString();
    }
}
