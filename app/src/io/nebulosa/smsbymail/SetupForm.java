package io.nebulosa.smsbymail;

import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.nebulosa.smsbymail.core.Config;

import java.util.function.Predicate;

/**
 * Settings that are typed: one field per line of the settings text. A whole such text, copied from
 * elsewhere, can be pasted and saved in one go.
 */
final class SetupForm {
    private static final int PLAIN = InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    private static final int MAIL = InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;

    private static final Object[][] REST = {{"contacts", R.string.f_contacts, MAIL},
        {"mail.subject", R.string.f_subject, PLAIN}};

    private final Screen activity;
    private final Config stored;
    private final Predicate<Config> save;
    private final Object[][] rows;
    private final EditText[] fields;

    private SetupForm(Screen activity, Config stored, Object[][] rows, Predicate<Config> save) {
        this.activity = activity;
        this.stored = stored;
        this.rows = rows;
        this.save = save;
        fields = new EditText[rows.length];
    }

    /** The optional things. */
    static void rest(Screen activity, Config stored, Predicate<Config> save) {
        new SetupForm(activity, stored, REST, save).show(R.string.s_rest, R.string.rest_help);
    }

    private void show(int title, int help) {
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(label(help));
        String[] now = stored.toText(false).split("\n");
        for (int i = 0; i < rows.length; i++) {
            box.addView(label((Integer) rows[i][1]));
            EditText f = new Field(activity);
            f.setInputType((Integer) rows[i][2]);
            f.setTextSize(17);
            for (String line : now) {
                if (line.startsWith(rows[i][0] + "=")) {
                    f.setText(line.substring(line.indexOf('=') + 1));
                }
            }
            fields[i] = f;
            box.addView(f);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton(R.string.save, null)
                .setNeutralButton(R.string.paste, null)
                .setNegativeButton(R.string.cancel, null)
                .setCancelable(false)
                .show();
        // Set here, not in the builder, so a mistake leaves the form open with what was typed.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(b -> {
            if (paste()) {
                dialog.dismiss();
            }
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            Config edited = read();
            if (edited != null && save.test(edited)) {
                dialog.dismiss();
            }
        });
    }

    private TextView label(int text) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(15);
        t.setPadding(0, 12, 0, 0);
        return t;
    }

    /** The settings with what the form says, or null after marking the field that is wrong. */
    private Config read() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < rows.length; i++) {
            String value = fields[i].getText().toString().replaceAll("[\r\n]", "").trim();
            text.append(rows[i][0]).append('=').append(value).append('\n');
        }
        try {
            return stored.edited(text.toString());
        } catch (Config.BadConfig e) {
            EditText wrong = fields[e.line - 1];
            wrong.setError(e.text(activity.engine().texts));
            wrong.requestFocus();
            return null;
        }
    }

    /** Takes a whole settings text (see docs/setup.md) and saves it; true when that worked. */
    private boolean paste() {
        Config pasted = Pasted.over(activity, stored);
        if (pasted == null || !save.test(pasted)) {
            return false;
        }
        Pasted.forget(activity);
        return true;
    }
}
