package io.nebulosa.smsbymail;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Health;
import io.nebulosa.smsbymail.core.Item;
import io.nebulosa.smsbymail.core.Router;
import io.nebulosa.smsbymail.core.Setup;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;
import java.util.TimeZone;

/**
 * The first run, one question per screen, and from then on the list of what was sent, under a
 * strip that says how the app is doing.
 */
public final class MainActivity extends Screen {
    private static final int ROWS = 60;
    private static final long LEFT_OUT_SHOWN = 7 * DateUtils.DAY_IN_MILLIS;

    /** The person went back from the SIMs to the mail server. */
    private boolean accountAgain;
    private boolean sending;
    /** Why the last test did not go out, or null. */
    private String testError;
    private Setup shown;
    private final OnBackInvokedCallback stepBack = this::stepBack;
    private boolean backTaken;
    /** The form of the mail server while it is on the screen; it outlives a rebuild. */
    private ServerForm server;
    private String[] draft;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            // The phone turned, or went dark at sunset.
            accountAgain = state.getBoolean("accountAgain");
            testError = state.getString("testError");
            draft = state.getStringArray("server");
        }
        Work.arm(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("accountAgain", accountAgain);
        state.putString("testError", testError);
        if (server != null) {
            state.putStringArray("server", server.draft());
        }
    }

    @Override
    void build(Snapshot s) {
        Setup at = Setup.of(s.sms, s.phone, s.config, s.stats);
        if (accountAgain && at == Setup.SIMS) {
            at = Setup.ACCOUNT;
        }
        takeBack(at == Setup.SIMS || at == Setup.TEST);
        if (at.step > 0) {
            steps(at.step);
        }
        margins(16, 8);
        switch (at) {
            case CONSENT:
                consent();
                break;
            case SMS:
                permission(R.string.ask_sms, R.string.ask_sms_why, R.string.allow_sms,
                        this::askSms);
                break;
            case PHONE:
                permission(R.string.ask_phone, R.string.ask_phone_why, R.string.allow_phone,
                        this::askPhone);
                break;
            case INBOX:
                question(R.string.ask_inbox, R.string.ask_inbox_why);
                page.addView(look.text(words(R.string.ask_inbox_note), 15, R.color.muted),
                        look.under(16));
                foot.addView(look.primary(words(R.string.inbox_yes), () -> inbox(true)));
                foot.addView(look.plain(words(R.string.inbox_no), () -> inbox(false)));
                break;
            case NOTICES:
                question(R.string.ask_notices, R.string.ask_notices_why);
                foot.addView(look.primary(words(R.string.notices_yes), this::askNotices));
                foot.addView(look.plain(words(R.string.inbox_no),
                        () -> remember(Stats.NOTICES, 1)));
                break;
            case ACCOUNT:
                account(s.configOrEmpty());
                break;
            case SIMS:
                sims(s);
                break;
            case TEST:
                tested(s.config);
                break;
            case ARRIVAL:
                arrival(s);
                break;
            default:
                list(s);
        }
        if (at != shown) {
            shown = at;
            toTop();
        }
    }

    // ---- The first run ----

    private void consent() {
        page.addView(look.title(words(R.string.consent_title)));
        page.addView(look.banner(R.drawable.i_alert, R.color.bad_back, R.color.bad_text,
                words(R.string.scam_title), words(R.string.scam)), look.under(12));
        page.addView(look.point(R.drawable.i_sms, Words.bold(this, R.string.consent_read)),
                look.under(14));
        page.addView(look.point(R.drawable.i_mail, Words.bold(this, R.string.consent_send)),
                look.under(12));
        page.addView(look.point(R.drawable.i_sim, Words.bold(this, R.string.consent_sims)),
                look.under(12));
        page.addView(look.point(R.drawable.i_check, Words.bold(this, R.string.consent_nobody)),
                look.under(12));
        page.addView(look.text(words(R.string.consent_others), 15, R.color.muted),
                look.under(12));
        foot.addView(look.primary(words(R.string.agree), this::agree));
        foot.addView(look.plain(words(R.string.not_now), this::finish));
    }

    private void agree() {
        try {
            Setup.agreed(engine().stats, now.config, System.currentTimeMillis());
        } catch (IOException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
            return;
        }
        refresh();
        if (!now.sms) {
            askSms();
        } else if (!now.phone) {
            askPhone();
        }
    }

    @Override
    void granted(int code) {
        refresh();
        // The two questions of Android come one after the other.
        if (code == ASK_SMS && !Sims.allowed(this)) {
            askPhone();
        }
    }

    private void steps(int step) {
        LinearLayout box = look.column();
        box.setPadding(look.dp(16), look.dp(12), look.dp(16), look.dp(4));
        box.addView(look.text(words(R.string.step, step), 15, R.color.muted));
        LinearLayout marks = look.row();
        for (int i = 1; i <= 5; i++) {
            View m = new View(this);
            m.setBackground(look.round(i <= step ? R.color.primary : R.color.disabled, 3));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, look.dp(6), 1);
            p.setMarginStart(i == 1 ? 0 : look.dp(6));
            marks.addView(m, p);
        }
        box.addView(marks, look.under(8));
        bar.addView(box);
    }

    private void question(int title, int why) {
        page.addView(look.title(words(title)));
        page.addView(look.text(words(why), 17, R.color.muted), look.under(12));
    }

    private void permission(int title, int why, int button, Runnable ask) {
        question(title, why);
        foot.addView(look.primary(words(button), ask));
    }

    private void account(Config config) {
        question(R.string.ask_account, R.string.ask_account_why);
        if (server == null) {
            server = new ServerForm(this, config, draft, this::serverSaved);
            draft = null;
        }
        server.show();
    }

    private void serverSaved(Config config) {
        server = null;
        accountAgain = false;
        now.config = config;
        rebuild();
    }

    private void sims(Snapshot s) {
        if (testError != null) {
            page.addView(look.banner(R.drawable.i_alert, R.color.bad_back, R.color.bad_text,
                    words(R.string.test_failed), Format.sentence(testError)));
        }
        TextView title = look.title(words(R.string.ask_sims));
        page.addView(title, look.under(testError == null ? 0 : 12));
        page.addView(look.text(words(R.string.ask_sims_why), 17, R.color.muted), look.under(12));
        SimCards cards = new SimCards(this, s);
        cards.present(page);
        cards.away(page);
        boolean ready = Router.on(s.sims, s.config.rules) > 0 && !sending;
        TextView send = look.primary(words(sending ? R.string.sending : R.string.send_test),
                () -> sendTest(s.config));
        send.setEnabled(ready);
        send.setAlpha(ready ? 1f : .4f);
        foot.addView(send);
        if (s.sims.isEmpty()) {
            foot.addView(look.plain(words(R.string.go_on_without), this::finishSetup));
        }
    }

    private void sendTest(Config config) {
        sending = true;
        testError = null;
        rebuild();
        TestMail.send(this, config, error -> {
            sending = false;
            testError = error;
            if (error == null) {
                remember(Stats.SETUP, Setup.STATE_TESTED);
            }
            rebuild();
            toTop();
        });
    }

    private void tested(Config config) {
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        String to = String.join(", ", TestMail.addresses(config));
        ImageView mail = look.icon(R.drawable.i_mail, 54, R.color.on_primary);
        LinearLayout disc = look.row();
        disc.setGravity(Gravity.CENTER);
        disc.setBackground(look.round(R.color.primary, 55));
        mail.setLayoutParams(look.size(look.dp(54), look.dp(54)));
        disc.addView(mail);
        LinearLayout.LayoutParams p = look.size(look.dp(110), look.dp(110));
        p.topMargin = look.dp(44);
        p.bottomMargin = look.dp(8);
        page.addView(disc, p);
        TextView title = look.title(words(R.string.check_mail));
        title.setGravity(Gravity.CENTER);
        page.addView(title, look.under(12));
        TextView where = look.text(Words.bold(this, R.string.test_went, to), 17, R.color.muted);
        where.setGravity(Gravity.CENTER);
        page.addView(where, look.under(12));
        foot.addView(look.primary(words(R.string.it_came),
                () -> remember(Stats.SETUP, Setup.STATE_MAIL_CAME)));
        foot.addView(look.plain(words(R.string.it_did_not), () -> new AlertDialog.Builder(this)
                .setMessage(words(R.string.not_come_help, to))
                .setPositiveButton(R.string.send_again, (d, w) -> {
                    remember(Stats.SETUP, Setup.STATE_OPEN);
                    sendTest(config);
                })
                .setNegativeButton(R.string.change_address, (d, w) -> stepBack())
                .show()));
    }

    /** What only a real SMS can prove, one SIM after the other. */
    private void arrival(Snapshot s) {
        Sim sim = Arrivals.doubtful(s.stats, s.sims, s.config.rules);
        if (sim == null) {
            finishSetup();
            return;
        }
        question(R.string.ask_arrival, R.string.ask_arrival_why);
        page.addView(look.point(R.drawable.i_sim, words(R.string.arrival_sim, sim.name,
                sim.slot + 1)), look.under(20));
        page.addView(look.point(R.drawable.i_back, words(R.string.arrival_close)),
                look.under(12));
        Maker maker = Maker.here(this);
        if (maker != null) {
            maker(maker, null);
        }
        foot.addView(look.plain(words(R.string.arrival_later), this::finishSetup));
    }

    /** The app works without it; it is there for who wants to do more. */
    private void maker(Maker maker, String title) {
        LinearLayout card = look.column();
        card.setBackground(look.round(R.color.surface, 18));
        card.setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(6));
        card.addView(look.medium(title == null ? words(R.string.maker_title) : title, 17,
                R.color.text));
        card.addView(look.text(words(R.string.maker_why, maker.name), 15, R.color.muted),
                look.under(4));
        card.addView(look.link(words(R.string.maker_open, maker.name), () -> openMaker(maker)),
                look.size(Look.WRAP, Look.WRAP));
        page.addView(card, look.under(20));
    }

    private void finishSetup() {
        engine().log("the setup is finished");
        remember(Stats.SETUP, Setup.STATE_DONE);
    }

    /** From the test to the SIMs, and from the SIMs to the mail server. */
    private void stepBack() {
        if (shown == Setup.TEST) {
            remember(Stats.SETUP, Setup.STATE_OPEN);
        } else {
            accountAgain = true;
            testError = null;
            rebuild();
        }
    }

    private void takeBack(boolean take) {
        if (take == backTaken) {
            return;
        }
        backTaken = take;
        if (take) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, stepBack);
        } else {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(stepBack);
        }
    }

    // ---- The list ----

    private void list(Snapshot s) {
        top(getString(R.string.app_name), false, R.drawable.i_gear, R.string.settings,
                () -> go(SettingsActivity.class));
        Health health = Health.of(s.sms, s.phone, s.config, s.sims, s.stats, s.waiting(),
                Trouble.refused(s.items), s.online, nothingLeft(s));
        bar.addView(strip(s, health));
        margins(12, 12);
        if (s.damaged > 0) {
            page.addView(look.banner(R.drawable.i_alert, R.color.warn_back, R.color.warn_text,
                    words(R.string.damaged, s.damaged), null));
        }
        if (System.currentTimeMillis() - s.stats.get(Stats.LEFT_OUT_AT) < LEFT_OUT_SHOWN) {
            page.addView(look.banner(R.drawable.i_alert, R.color.warn_back, R.color.warn_text,
                    words(R.string.left_out, s.stats.get(Stats.LEFT_OUT)), null),
                    look.under(page.getChildCount() == 0 ? 0 : 12));
        }
        Maker maker = health == Health.BLOCKED ? Maker.here(this) : null;
        if (maker != null) {
            maker(maker, words(R.string.maker_blocked));
        }
        todo(s, health);
        if (s.phone) {
            int on = Router.on(s.sims, s.configOrEmpty().rules);
            int off = s.sims.size() - on;
            LinearLayout g = look.group();
            g.addView(look.item(R.drawable.i_sim, R.color.primary, words(R.string.your_sims),
                    s.sims.isEmpty() ? words(R.string.no_sims)
                            : Words.count(this, R.plurals.are_on, on)
                                    + (off == 0 ? "" : ", " + words(R.string.are_off, off)),
                    go(), () -> go(SimsActivity.class)));
            page.addView(g, look.under(page.getChildCount() == 0 ? 0 : 12));
        }
        sent(s);
    }

    private LinearLayout strip(Snapshot s, Health h) {
        Trouble t = Trouble.of(this, h, s.stats, s.waiting(), h == Health.BLOCKED
                || h == Health.UNPROVED ? Arrivals.doubtful(s.stats, s.sims, s.config.rules)
                : null);
        int button = 0;
        Runnable action = null;
        switch (h) {
            case NO_SMS:
                button = R.string.allow_sms;
                action = this::askSms;
                break;
            case NO_PHONE:
                button = R.string.allow_phone;
                action = this::askPhone;
                break;
            case UNREADABLE:
                button = R.string.set_up_again;
                action = this::setUpAgain;
                break;
            case NO_ACCOUNT:
                button = R.string.set_server;
                action = () -> go(ServerActivity.class);
                break;
            case LOGIN:
                button = R.string.fix_server;
                action = () -> go(ServerActivity.class);
                break;
            case NO_SIM:
                button = R.string.choose_sim;
                action = () -> go(SimsActivity.class);
                break;
            default:
        }
        int back = h.tone == Health.Tone.OK ? R.color.ok_back
                : h.tone == Health.Tone.WARN ? R.color.warn_back : R.color.bad_back;
        int front = h.tone == Health.Tone.OK ? R.color.ok_text
                : h.tone == Health.Tone.WARN ? R.color.warn_text : R.color.bad_text;
        int icon = h == Health.FINE ? R.drawable.i_check
                : h == Health.OFFLINE ? R.drawable.i_off : R.drawable.i_alert;
        LinearLayout box = look.column();
        box.setBackgroundColor(getColor(back));
        box.setPadding(look.dp(20), look.dp(14), look.dp(20), look.dp(14));
        look.headline(box, icon, front, words(t.title), 19, 10);
        if (t.what != null) {
            box.addView(look.text(t.what, 16, front), look.under(8));
        }
        if (button != 0) {
            box.addView(look.urgent(words(button), action), look.under(12));
        }
        return box;
    }

    private void setUpAgain() {
        try {
            Setup.again(engine().stats);
        } catch (IOException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
        }
        refresh();
    }

    private static boolean nothingLeft(Snapshot s) {
        return s.battery && s.kept && s.stats.get(Stats.INBOX) != 0
                && s.stats.get(Stats.NOTICES) != 0;
    }

    /** What Android still has to be told, one thing at a time, with its reason. */
    private void todo(Snapshot s, Health health) {
        if (!s.sms || !s.phone || nothingLeft(s)) {
            return;
        }
        if (s.battery && s.kept && s.stats.get(Stats.INBOX) != 0) {
            card(health, R.string.ask_notices_why, R.string.notices_yes, this::askNotices,
                    () -> remember(Stats.NOTICES, 1));
            return;
        }
        boolean ask = s.battery && s.kept;
        int why = !s.battery ? R.string.battery_why : ask ? R.string.ask_inbox_why
                : R.string.unused_why;
        int what = !s.battery ? R.string.battery : ask ? R.string.inbox_yes : R.string.unused;
        Runnable action = !s.battery ? this::askBattery : ask ? () -> inbox(true)
                : this::askUnused;
        card(health, why, what, action, ask ? () -> inbox(false) : null);
    }

    /** @param no what a "no, thanks" does, or null when there is no such answer */
    private void card(Health health, int why, int what, Runnable action, Runnable no) {
        LinearLayout card = look.column();
        card.setBackground(look.round(R.color.surface, 18));
        card.setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(14));
        // The strip says it already when there is nothing worse to say.
        if (health != Health.UNFINISHED) {
            card.addView(look.medium(words(R.string.todo_title), 17, R.color.text));
        }
        card.addView(look.text(words(why), 15, R.color.muted), look.under(4));
        card.addView(look.primary(words(what), action), look.under(12));
        if (no != null) {
            card.addView(look.plain(words(R.string.inbox_no), no));
        }
        page.addView(card, look.under(page.getChildCount() == 0 ? 0 : 12));
    }

    /** Newest first, by day. Who wrote and where it went, never what it said. */
    private void sent(Snapshot s) {
        String day = "";
        LinearLayout group = null;
        int rows = 0;
        for (int i = s.items.size() - 1; i >= 0 && rows < ROWS; i--) {
            Item item = s.items.get(i);
            String its = Format.date("yyyyMMdd", item.receivedAt, TimeZone.getDefault());
            if (!its.equals(day)) {
                day = its;
                page.addView(look.section(dayName(item.receivedAt)), look.under(16));
                group = look.group();
                page.addView(group, look.under(8));
            }
            if (item.deliveries.isEmpty()) {
                group.addView(row(item, null));
                rows++;
            }
            for (Item.Delivery d : item.deliveries) {
                group.addView(row(item, d));
                rows++;
            }
        }
        if (rows == 0) {
            TextView none = look.medium(words(R.string.empty_title), 17, R.color.text);
            none.setGravity(Gravity.CENTER);
            page.addView(none, look.under(40));
            TextView what = look.text(words(R.string.empty), 15, R.color.muted);
            what.setGravity(Gravity.CENTER);
            page.addView(what, look.under(6));
        }
    }

    private String dayName(long at) {
        return DateUtils.isToday(at) ? words(R.string.today)
                : DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) ? words(R.string.yesterday)
                        : DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_DATE);
    }

    private View row(Item item, Item.Delivery d) {
        boolean sent = d != null && d.sentAt > 0;
        boolean refused = d != null && d.refused();
        LinearLayout end = look.row();
        int color = sent ? R.color.primary : R.color.warn_text;
        TextView t = look.medium(sent ? hour(d.sentAt)
                : words(refused ? R.string.row_failed : R.string.row_waits), 14, color);
        end.addView(t);
        View mark = look.icon(sent ? R.drawable.i_check : refused ? R.drawable.i_alert
                : R.drawable.i_clock, 18, color);
        ((LinearLayout.LayoutParams) mark.getLayoutParams()).setMarginStart(look.dp(4));
        end.addView(mark);
        String about = item.simLabel + (d == null ? "" : " \u2192\n" + d.to);
        return look.item(R.drawable.i_sms, R.color.primary, item.sender, about, end,
                () -> detail(item, d));
    }

    private void detail(Item item, Item.Delivery d) {
        StringBuilder b = new StringBuilder();
        b.append(words(R.string.detail_came, when(item.receivedAt), item.simLabel)).append('\n');
        if (d != null) {
            b.append("\u2192 ").append(d.to).append('\n');
        }
        b.append(d != null && d.sentAt > 0 ? words(R.string.detail_sent, when(d.sentAt))
                : words(R.string.detail_waits));
        if (d != null && !d.error.isEmpty()) {
            b.append('\n').append(words(R.string.detail_why, d.error));
        }
        if (item.isLate()) {
            b.append("\n\n").append(words(R.string.detail_late));
        }
        b.append("\n\n").append(words(R.string.detail_no_text));
        new AlertDialog.Builder(this).setTitle(item.sender).setMessage(b)
                .setPositiveButton(R.string.close, null).show();
    }
}
