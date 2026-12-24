package io.nebulosa.smsbymail;

import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.TransportException;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * The mail server: typed field by field, or pasted whole. It is tried before it is saved. A
 * stored password is never shown, only kept when the field stays empty.
 */
final class ServerForm {
    private static final int TIMEOUT_MS = 15 * 1000;
    private static final int PLAIN = InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    private static final String TLS_PORT = "465";
    private static final String STARTTLS_PORT = "587";

    private final Screen screen;
    private final Look look;
    private final Consumer<Config> done;
    /** What the fields are written over: the stored settings, or the ones pasted. */
    private Config base;

    private final LinearLayout box;
    private final RadioButton tls;
    private final RadioButton startTls;
    private final EditText host;
    private final EditText port;
    private final EditText user;
    private final EditText password;
    private final EditText from;
    private final TextView passwordName;
    private boolean pasted;
    private boolean trying;
    /** Why the last try failed, or null. */
    private String error;

    /**
     * @param draft what {@link #draft} gave before the screen was made again, or null
     * @param done gets the settings once they are saved
     */
    ServerForm(Screen screen, Config stored, String[] draft, Consumer<Config> done) {
        this.screen = screen;
        this.done = done;
        look = screen.look;
        base = stored;
        box = look.column();
        host = field(name(R.string.f_host), PLAIN);
        host.setHint("smtp.example.com");
        name(R.string.f_security);
        RadioGroup security = new Unfilled.Choices(screen);
        security.setOrientation(LinearLayout.HORIZONTAL);
        tls = choice(security, "TLS");
        startTls = choice(security, "STARTTLS");
        box.addView(security);
        port = field(name(R.string.f_port), InputType.TYPE_CLASS_NUMBER);
        user = field(name(R.string.f_user), PLAIN);
        passwordName = name(R.string.f_password);
        password = field(passwordName, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        from = field(name(R.string.f_from), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        fill(stored);
        if (draft != null) {
            host.setText(draft[0]);
            (draft[1].isEmpty() ? tls : startTls).setChecked(true);
            port.setText(draft[2]);
            user.setText(draft[3]);
            from.setText(draft[4]);
        }
        // Each kind of security has its usual port; one that was typed stays.
        security.setOnCheckedChangeListener((group, id) -> {
            String usual = id == tls.getId() ? STARTTLS_PORT : TLS_PORT;
            if (port.getText().toString().equals(usual)) {
                port.setText(id == tls.getId() ? TLS_PORT : STARTTLS_PORT);
            }
        });
        // Often they are the same, so it is offered; but many users are not an address.
        user.setOnFocusChangeListener((v, in) -> {
            if (!in && from.getText().length() == 0 && Config.isAddress(text(user))) {
                from.setText(text(user));
            }
        });
    }

    /** What is typed, without the password, for when Android makes the screen again. */
    String[] draft() {
        return new String[] {text(host), startTls.isChecked() ? "starttls" : "", text(port),
            text(user), text(from)};
    }

    /** Puts the form in the page and its buttons at the foot. */
    void show() {
        if (error != null) {
            screen.page.addView(look.banner(R.drawable.i_alert, R.color.bad_back,
                    R.color.bad_text, screen.words(R.string.try_failed), Format.sentence(error)), look.under(12));
        }
        screen.page.addView(look.link(screen.words(R.string.paste), this::paste),
                look.size(Look.WRAP, Look.WRAP));
        screen.page.addView(box);
        TextView go = look.primary(screen.words(trying ? R.string.trying : R.string.try_server),
                () -> attempt(read()));
        go.setEnabled(!trying);
        go.setAlpha(trying ? .4f : 1f);
        screen.foot.addView(go);
        if (error != null) {
            screen.foot.addView(look.plain(screen.words(R.string.save_anyway),
                    () -> save(read())));
        }
    }

    private TextView name(int text) {
        TextView t = look.text(screen.words(text), 15, R.color.muted);
        box.addView(t, look.under(box.getChildCount() == 0 ? 0 : 10));
        return t;
    }

    private EditText field(TextView name, int type) {
        EditText f = new Field(screen);
        f.setId(View.generateViewId());
        name.setLabelFor(f.getId());
        f.setInputType(type);
        f.setTextSize(17);
        f.setTextColor(look.color(R.color.text));
        f.setHintTextColor(look.color(R.color.muted));
        box.addView(f);
        return f;
    }

    private RadioButton choice(RadioGroup group, String name) {
        RadioButton r = new Unfilled.Choice(screen);
        r.setId(View.generateViewId());
        r.setText(name);
        r.setTextSize(17);
        r.setTextColor(look.color(R.color.text));
        r.setButtonTintList(ColorStateList.valueOf(look.color(R.color.primary)));
        r.setMinHeight(look.dp(48));
        r.setPadding(look.dp(6), 0, look.dp(24), 0);
        group.addView(r);
        return r;
    }

    private static String text(EditText field) {
        return field.getText().toString().replaceAll("[\r\n]", "").trim();
    }

    private void fill(Config c) {
        host.setText(c.host);
        (c.security == Config.Security.TLS ? tls : startTls).setChecked(true);
        port.setText(String.valueOf(c.port));
        user.setText(c.user);
        password.setText("");
        passwordName.setText(c.password.isEmpty() ? R.string.f_password
                : R.string.f_password_kept);
        from.setText(c.from);
    }

    /** The settings with what the form says, or null after marking the field that is wrong. */
    private Config read() {
        for (EditText needed : new EditText[] {host, from}) {
            if (text(needed).isEmpty()) {
                wrong(needed, screen.words(R.string.missing));
                return null;
            }
        }
        EditText[] lines = {host, port, null, user, password, from};
        try {
            Config c = base.edited("smtp.host=" + text(host) + "\nsmtp.port=" + text(port)
                    + "\nsmtp.security=" + (tls.isChecked() ? "tls" : "starttls")
                    + "\nsmtp.user=" + text(user) + "\nsmtp.password=" + text(password)
                    + "\nfrom=" + text(from));
            // The stored password is only for the same server and user (see Config.edited).
            if (c.password.isEmpty() && !c.user.isEmpty()) {
                wrong(password, screen.words(R.string.missing));
                return null;
            }
            return c;
        } catch (Config.BadConfig e) {
            wrong(lines[e.line - 1], e.text(screen.engine().texts));
            return null;
        }
    }

    private static void wrong(EditText field, String why) {
        field.setError(why);
        field.requestFocus();
    }

    private void paste() {
        Config whole = Pasted.over(screen, base);
        if (whole != null) {
            pasted = true;
            base = whole;
            fill(whole);
            attempt(read());
        }
    }

    /** Connects and signs in with these settings, and saves them if that works. */
    private void attempt(Config config) {
        if (config == null) {
            return;
        }
        trying = true;
        error = null;
        screen.rebuild();
        Engine engine = screen.engine();
        new Thread(() -> {
            String why = null;
            try {
                Sender.transport(config, engine.texts, TIMEOUT_MS).check();
            } catch (TransportException e) {
                why = e.getMessage();
            } catch (IOException goodbye) {
                engine.log("the server closed the test badly: " + goodbye);
            }
            engine.log("server test: " + (why == null ? "it works" : why));
            String said = why;
            screen.runOnUiThread(() -> tried(config, said));
        }, "server-test").start();
    }

    private void tried(Config config, String why) {
        if (screen.isDestroyed()) {
            return;
        }
        trying = false;
        error = why;
        if (why != null) {
            screen.rebuild();
            screen.toTop();
            return;
        }
        try {
            screen.engine().stats.sessionWorked();
        } catch (IOException e) {
            screen.say(screen.words(R.string.not_saved, e.getClass().getSimpleName()));
        }
        Toast.makeText(screen, R.string.try_ok, Toast.LENGTH_SHORT).show();
        save(config);
    }

    private void save(Config config) {
        if (config == null) {
            return;
        }
        if (!screen.save(config)) {
            screen.rebuild();
            return;
        }
        if (pasted) {
            Pasted.forget(screen);
        }
        done.accept(config);
    }
}
