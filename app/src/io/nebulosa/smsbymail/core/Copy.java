package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

/** What sending needs before the phone is unlocked, and nothing else. */
public final class Copy {
    public final Config config;
    /** What was handled before the restart, see {@link Ledger#known}. */
    public final Set<String> known;
    private final Map<Integer, Long> since = new HashMap<>();

    private Copy(Config config, Set<String> known) {
        this.config = config;
        this.known = known;
    }

    /** Since when that SIM is on; 0 when it is not. */
    public long since(int subId) {
        return since.getOrDefault(subId, 0L);
    }

    public static String text(Config config, Stats stats, List<String> known) {
        TreeMap<String, String> all = new TreeMap<>();
        all.put("settings", config.withoutContacts().toText(true));
        all.put("known", String.join(",", known));
        for (Rule r : config.rules) {
            all.put("since." + r.subId, Long.toString(Arrivals.since(stats, r.subId)));
        }
        StringBuilder t = new StringBuilder();
        for (Map.Entry<String, String> e : all.entrySet()) {
            Properties one = new Properties();
            one.setProperty(e.getKey(), e.getValue());
            StringWriter w = new StringWriter();
            try {
                one.store(w, null);
            } catch (IOException never) {
                throw new IllegalStateException(never);
            }
            // Without the line with the date, so that the same content is the same text.
            t.append(w.toString().replaceAll("(?m)^#.*\\R", ""));
        }
        return t.toString();
    }

    public static Copy read(String text) throws IOException, Config.BadConfig {
        Properties p = new Properties();
        p.load(new StringReader(text));
        Copy c = new Copy(Config.parse(p.getProperty("settings", "")),
                new HashSet<>(List.of(p.getProperty("known", "").split(","))));
        for (Rule r : c.config.rules) {
            c.since.put(r.subId, Long.parseLong(p.getProperty("since." + r.subId, "0")));
        }
        return c;
    }
}
