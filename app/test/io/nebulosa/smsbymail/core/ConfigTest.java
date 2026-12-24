package io.nebulosa.smsbymail.core;

import java.util.Arrays;
import java.util.Collections;

public final class ConfigTest {
    static final String TEXT = "# comment\n"
            + "smtp.host = mail.example.com\r\n"
            + "smtp.port=465\n"
            + "smtp.security=tls\n"
            + "smtp.user=user\n"
            + "smtp.password=a=b\\c #d\n"
            + "from=courier@example.com\n"
            + "contacts=a@example.com, b@example.com\n"
            + "mail.subject=SMS {sender} = {date}\n";

    public void testReadsEveryKey() throws Exception {
        Config c = Config.parse(TEXT);
        Check.same("mail.example.com", c.host);
        Check.same(465, c.port);
        Check.same(Config.Security.TLS, c.security);
        Check.same("user", c.user);
        Check.same("a=b\\c #d", c.password);
        Check.same("courier@example.com", c.from);
        Check.same(Arrays.asList("a@example.com", "b@example.com"), c.contacts);
        Check.same("SMS {sender} = {date}", c.subject);
        Check.that(c.canSend(), "complete settings can send");
    }

    public void testStoredTextReadsBackTheSame() throws Exception {
        Config c = Config.parse(TEXT).withRule(
                new Rule(3, "00101", "On|e\nTwo", Arrays.asList("a@example.com")));
        Config back = Config.parse(c.toText(true));
        Check.same(c.toText(true), back.toText(true));
        Check.same("On e Two", back.rules.get(0).label);
        Check.same("00101", back.rules.get(0).mccMnc);
        Check.same(3, back.rules.get(0).subId);
    }

    public void testEditorTextHidesThePasswordAndTheRules() throws Exception {
        Config c = Config.parse(TEXT).withRule(
                new Rule(3, "00101", "One", Arrays.asList("a@example.com")));
        String shown = c.toText(false);
        Check.hasNot(shown, "a=b");
        Check.hasNot(shown, "rule.");
        // Saving it again without typing a password keeps both.
        Config saved = c.edited(shown.replace("port=465", "port=466"));
        Check.same("a=b\\c #d", saved.password);
        Check.same(1, saved.rules.size());
        Check.same(466, saved.port);
    }

    public void testKeptPasswordNeverGoesToAnotherServer() throws Exception {
        Config c = Config.parse(TEXT);
        String moved = c.toText(false).replace("mail.example.com", "evil.example.net");
        Check.same("", c.edited(moved).password);
    }

    public void testOneRulePerSim() throws Exception {
        Config c = Config.parse(TEXT)
                .withRule(new Rule(3, "", "x", Arrays.asList("a@example.com")))
                .withRule(new Rule(4, "", "y", Arrays.asList("a@example.com")))
                .withRule(new Rule(3, "", "x", Arrays.asList("b@example.com")));
        Check.same(2, c.rules.size());
        Check.same(Arrays.asList("b@example.com"),
                Router.route(3, null, c.rules).rule.to);
        Check.same(1, c.withoutRule(3).rules.size());
    }

    public void testSwitchedOffItsAddressesStayOnOffer() throws Exception {
        Config c = Config.parse("contacts=a@example.com")
                .withRule(new Rule(3, "", "One", Arrays.asList("b@example.com")));
        Config off = c.switchedOff(3);
        Check.same(0, off.rules.size());
        Check.same(Arrays.asList("a@example.com", "b@example.com"), off.contacts);
        Check.same(off.contacts, off.addresses());
    }

    public void testAWholeBlockIsReadInOneGo() throws Exception {
        // As it is copied from a mail or a chat, over settings that were already there.
        Config c = Config.parse("contacts=old@example.com")
                .withRule(new Rule(3, "", "One", Arrays.asList("b@example.com")))
                .edited("\n" + TEXT.replace("\n", "  \n") + "\n");
        Check.that(c.canSend(), "ready");
        Check.same("a=b\\c #d", c.password);
        Check.same(Arrays.asList("a@example.com", "b@example.com"), c.contacts);
        Check.same(1, c.rules.size());
    }

    public void testRefusesWhatItCannotUse() {
        for (String bad : new String[] {
            "smtp.hots=x", "no equals sign", "smtp.port=abc", "smtp.port=70000",
            "smtp.security=none", "from=not an address",
            "contacts=a@example.com,b", "from=a@example.com>\u0007", "smtp.host=a b",
            "rule.x=00101|t|a@example.com", "rule.1=only"}) {
            Check.fails(Config.BadConfig.class, () -> Config.parse(bad));
        }
    }

    public void testErrorNamesTheKeyAndNeverTheValue() {
        Config.BadConfig e = Check.fails(Config.BadConfig.class,
                () -> Config.parse("smtp.passwrd=hunter2"));
        Check.hasNot(e.getMessage(), "hunter2");
        Check.has(e.text(ResTexts.english()), "smtp.passwrd");
        Check.same(1, e.line);
        e = Check.fails(Config.BadConfig.class, () -> Config.parse("hunter2"));
        Check.hasNot(e.getMessage(), "hunter2");
    }

    public void testEmptyIsNotReady() throws Exception {
        Config c = Config.parse("");
        Check.that(!c.canSend(), "empty settings cannot send");
        Check.same(Collections.emptyList(), c.rules);
    }
}
