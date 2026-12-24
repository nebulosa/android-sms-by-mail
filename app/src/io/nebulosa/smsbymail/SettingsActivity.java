package io.nebulosa.smsbymail;

import android.app.AlertDialog;
import android.provider.Settings;
import android.widget.LinearLayout;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;

/** What is touched once, or when something fails. */
public final class SettingsActivity extends Screen {
    @Override
    void build(Snapshot s) {
        top(words(R.string.settings), true, 0, 0, null);
        margins(12, 0);
        Config config = s.configOrEmpty();

        LinearLayout account = section(R.string.s_account);
        account.addView(look.item(R.drawable.i_mail, R.color.primary, config.canSend()
                ? config.from : words(R.string.no_account), config.canSend()
                        ? words(R.string.by_smtp, config.host) : null, null, null));
        if (config.canSend()) {
            row(account, R.string.send_test, null, () -> test(config));
        }
        row(account, R.string.s_smtp, null, () -> go(ServerActivity.class));
        row(account, R.string.s_rest, words(R.string.rest_help),
                () -> SetupForm.rest(this, config, this::save));

        LinearLayout may = section(R.string.s_permissions);
        permission(may, R.string.p_sms, s.sms, this::askSms);
        permission(may, R.string.p_phone, s.phone, this::askPhone);
        permission(may, R.string.p_notices, Trouble.mayTell(this), this::askNotices);
        permission(may, R.string.p_battery, s.battery, this::askBattery);
        permission(may, R.string.p_unused, s.kept, this::askUnused);

        LinearLayout sure = section(R.string.s_sure);
        row(sure, R.string.s_inbox, words(s.inbox ? R.string.inbox_on : R.string.off),
                s.inbox ? () -> confirm(words(R.string.inbox_stop), () -> inbox(false))
                        : this::inboxAgain);
        if (s.inbox) {
            boolean early = s.stats.get(Stats.EARLY) == Stats.YES;
            row(sure, R.string.s_early, words(early ? R.string.early_on : R.string.off),
                    () -> confirm(words(early ? R.string.early_stop : R.string.early_ask),
                            () -> early(!early)));
        }
        Maker maker = Maker.here(this);
        if (maker != null) {
            sure.addView(look.item(0, 0, words(R.string.maker_open, maker.name),
                    words(R.string.maker_short), go(), () -> openMaker(maker)));
        }

        LinearLayout app = section(R.string.s_app);
        row(app, R.string.language, words(R.string.language_now),
                () -> open(Settings.ACTION_APP_LOCALE_SETTINGS));
        row(app, R.string.diagnosis, words(R.string.diagnosis_what),
                () -> go(DiagnosisActivity.class));
        String source = getString(R.string.source_url);
        row(app, R.string.source, source, () -> browse(source));
        page.addView(look.text(getString(R.string.app_name) + " " + Report.version(this) + "\n"
                + words(R.string.only_sms), 14, R.color.muted), look.under(12));
    }

    private void early(boolean on) {
        try {
            Early.set(this, engine(), on);
        } catch (IOException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
        }
        refresh();
    }

    private void inboxAgain() {
        confirm(words(R.string.ask_inbox) + "\n\n" + words(R.string.ask_inbox_why) + "\n\n"
                + words(R.string.ask_inbox_note), () -> inbox(true));
    }

    private LinearLayout section(int title) {
        page.addView(look.section(words(title)), look.under(page.getChildCount() == 0 ? 0 : 16));
        LinearLayout g = look.group();
        page.addView(g, look.under(8));
        return g;
    }

    private void row(LinearLayout to, int name, String about, Runnable action) {
        to.addView(look.item(0, 0, words(name), about, go(), action));
    }

    private void permission(LinearLayout to, int name, boolean given, Runnable ask) {
        to.addView(look.item(given ? R.drawable.i_check : R.drawable.i_alert,
                given ? R.color.primary : R.color.bad_text, words(name),
                words(given ? R.string.p_yes : R.string.p_no), given ? null : go(),
                given ? null : ask));
    }

    private void test(Config config) {
        if (TestMail.addresses(config).isEmpty()) {
            say(words(R.string.test_no_address));
            return;
        }
        confirm(words(R.string.test_sure, String.join(", ", TestMail.addresses(config))), () -> {
            AlertDialog wait = new AlertDialog.Builder(this).setMessage(R.string.sending)
                    .setCancelable(false).show();
            TestMail.send(this, config, error -> {
                wait.dismiss();
                say(error == null ? words(R.string.test_ok)
                        : words(R.string.test_failed) + ": " + error);
            });
        });
    }
}
