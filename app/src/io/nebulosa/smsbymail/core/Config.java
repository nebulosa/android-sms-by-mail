package io.nebulosa.smsbymail.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The settings, as "key=value" lines: the same text is typed or pasted on the screen and stored
 * (encrypted) on disk. Immutable. A {@link BadConfig} never repeats a value, which could be the
 * password.
 */
public final class Config {
    public enum Security { TLS, STARTTLS }

    public static final class BadConfig extends Exception {
        private static final long serialVersionUID = 1;

        /** Which line of the text, from 1. */
        public final int line;
        private final Msg what;
        private final String key;

        BadConfig(int line, Msg what, String key) {
            super("line " + line + ": " + what + " " + key);
            this.line = line;
            this.what = what;
            this.key = key;
        }

        /** For the screen. */
        public String text(Texts texts) {
            return key.isEmpty() ? texts.get(what) : texts.get(what, key);
        }
    }

    private static final Pattern ADDRESS =
            Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{}~-]+@[A-Za-z0-9.-]+");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]+");

    /** Nothing set up yet. */
    public static final Config EMPTY = new Config(new Builder());

    public final String host;
    public final int port;
    public final Security security;
    public final String user;
    public final String password;
    public final String from;
    /** Addresses offered when a SIM is assigned, so nobody types them on the phone. */
    public final List<String> contacts;
    /** The subject of a forwarded SMS, with {sender} and {date}; "" for the app's own. */
    public final String subject;
    /** Whose RCS messages are not forwarded: Android shows its own list of these to no app. */
    private final List<String> blocked;
    public final List<Rule> rules;

    private Config(Builder b) {
        host = b.host;
        port = b.port;
        security = b.security;
        user = b.user;
        password = b.password;
        from = b.from;
        contacts = Collections.unmodifiableList(b.contacts);
        subject = b.subject;
        blocked = b.blocked;
        rules = Collections.unmodifiableList(b.rules);
    }

    private static final class Builder {
        String host = "";
        int port = 465;
        Security security = Security.TLS;
        String user = "";
        String password = "";
        String from = "";
        List<String> contacts = new ArrayList<>();
        String subject = "";
        List<String> blocked = new ArrayList<>();
        List<Rule> rules = new ArrayList<>();

        Builder() {}

        Builder(Config c) {
            host = c.host;
            port = c.port;
            security = c.security;
            user = c.user;
            password = c.password;
            from = c.from;
            contacts = new ArrayList<>(c.contacts);
            subject = c.subject;
            blocked = c.blocked;
            rules = new ArrayList<>(c.rules);
        }
    }

    public static Config parse(String text) throws BadConfig {
        Builder b = new Builder();
        read(b, text);
        return new Config(b);
    }

    private static void read(Builder b, String text) throws BadConfig {
        String[] lines = text.split("\r?\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                throw new BadConfig(i + 1, Msg.cfg_no_equals, "");
            }
            read(b, i + 1, line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
    }

    private static void read(Builder b, int line, String key, String value) throws BadConfig {
        switch (key) {
            case "smtp.host":
                b.host = matching(HOST, value, line, Msg.cfg_host);
                break;
            case "smtp.port":
                b.port = number(value, 1, 65535, line);
                break;
            case "smtp.security":
                if (!value.equals("tls") && !value.equals("starttls")) {
                    throw new BadConfig(line, Msg.cfg_security, "");
                }
                b.security = value.equals("tls") ? Security.TLS : Security.STARTTLS;
                break;
            case "smtp.user":
                b.user = value;
                break;
            case "smtp.password":
                b.password = value;
                break;
            case "from":
                b.from = matching(ADDRESS, value, line, Msg.cfg_address);
                break;
            case "contacts":
                b.contacts = addresses(value, line);
                break;
            case "mail.subject":
                b.subject = value;
                break;
            case "rcs.blocked":
                b.blocked = new ArrayList<>(List.of(value.split(" *, *")));
                b.blocked.removeIf(String::isEmpty);
                break;
            default:
                if (!key.startsWith("rule.")) {
                    throw new BadConfig(line, Msg.cfg_unknown_key, key);
                }
                String[] f = value.split("\\|", -1);
                if (f.length != 3) {
                    throw new BadConfig(line, Msg.cfg_rule, "");
                }
                int subId = number(key.substring(5), 0, Integer.MAX_VALUE, line);
                put(b.rules, new Rule(subId, f[0], f[1], addresses(f[2], line)));
        }
    }

    private static String matching(Pattern p, String value, int line, Msg what)
            throws BadConfig {
        if (!value.isEmpty() && !p.matcher(value).matches()) {
            throw new BadConfig(line, what, "");
        }
        return value;
    }

    private static int number(String value, int min, int max, int line) throws BadConfig {
        if (value.matches("[0-9]{1,10}")) {
            long n = Long.parseLong(value);
            if (n >= min && n <= max) {
                return (int) n;
            }
        }
        throw new BadConfig(line, Msg.cfg_range, "");
    }

    private static List<String> addresses(String value, int line) throws BadConfig {
        List<String> out = new ArrayList<>();
        for (String a : value.split(",")) {
            a = a.trim();
            if (a.isEmpty() || out.contains(a)) {
                continue;
            }
            if (!isAddress(a)) {
                throw new BadConfig(line, Msg.cfg_address, "");
            }
            out.add(a);
        }
        return out;
    }

    public static boolean isAddress(String text) {
        return ADDRESS.matcher(text).matches();
    }

    private static void put(List<Rule> rules, Rule rule) {
        rules.removeIf(r -> r.subId == rule.subId);
        rules.add(rule);
    }

    /** @param whole true to store it; false for the screen, without the password and the rules */
    public String toText(boolean whole) {
        StringBuilder t = new StringBuilder();
        t.append("smtp.host=").append(host).append('\n');
        t.append("smtp.port=").append(port).append('\n');
        t.append("smtp.security=").append(security == Security.TLS ? "tls" : "starttls")
                .append('\n');
        t.append("smtp.user=").append(user).append('\n');
        t.append("smtp.password=").append(whole ? password : "").append('\n');
        t.append("from=").append(from).append('\n');
        t.append("contacts=").append(String.join(",", contacts)).append('\n');
        t.append("mail.subject=").append(subject).append('\n');
        if (!blocked.isEmpty()) {
            // Only then: a version without this line would not take the settings.
            t.append("rcs.blocked=").append(String.join(",", blocked)).append('\n');
        }
        if (whole) {
            for (Rule r : rules) {
                t.append("rule.").append(r.subId).append('=').append(r.mccMnc).append('|')
                        .append(r.label).append('|').append(String.join(",", r.to)).append('\n');
            }
        }
        return t.toString();
    }

    /**
     * These settings with the lines of text over them. The rules stay. An empty password means
     * "the one it had", but only for the same server and user: otherwise a changed server name
     * would be enough to have the stored password sent elsewhere.
     */
    public Config edited(String text) throws BadConfig {
        Builder b = new Builder(this);
        b.password = "";
        read(b, text);
        if (b.password.isEmpty() && b.host.equals(host) && b.user.equals(user)) {
            b.password = password;
        }
        return new Config(b);
    }

    public Config withoutContacts() {
        Builder b = new Builder(this);
        b.contacts = new ArrayList<>();
        return new Config(b);
    }

    public Config withRule(Rule rule) {
        Builder b = new Builder(this);
        put(b.rules, rule);
        return new Config(b);
    }

    public Config withoutRule(int subId) {
        Builder b = new Builder(this);
        b.rules.removeIf(r -> r.subId == subId);
        return new Config(b);
    }

    /** Without that rule; its addresses stay among the ones on offer. */
    public Config switchedOff(int subId) {
        Builder b = new Builder(withoutRule(subId));
        for (Rule r : rules) {
            for (String to : r.to) {
                if (r.subId == subId && !b.contacts.contains(to)) {
                    b.contacts.add(to);
                }
            }
        }
        return new Config(b);
    }

    /** Every address known here: what is offered for a SIM. */
    public List<String> addresses() {
        Set<String> all = new LinkedHashSet<>();
        for (Rule r : rules) {
            all.addAll(r.to);
        }
        all.addAll(contacts);
        return new ArrayList<>(all);
    }

    /** The whole sender, in capitals or not. */
    boolean isBlocked(String sender) {
        return blocked.stream().anyMatch(sender.trim()::equalsIgnoreCase);
    }

    public boolean canSend() {
        return !host.isEmpty() && !from.isEmpty();
    }
}
