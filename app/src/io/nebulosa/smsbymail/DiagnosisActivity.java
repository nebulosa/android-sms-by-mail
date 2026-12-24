package io.nebulosa.smsbymail;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.widget.TextView;

import java.io.IOException;

/** Everything someone needs to help from far away, to be read out or copied. */
public final class DiagnosisActivity extends Screen {
    private static final int SHOWN = 20;

    @Override
    void build(Snapshot s) {
        top(words(R.string.diagnosis), true, 0, 0, null);
        margins(16, 0);
        page.addView(mono(Report.state(this, s)));
        page.addView(look.section(words(R.string.last_lines)), look.under(16));
        page.addView(mono(String.join("\n",
                s.log.subList(Math.max(0, s.log.size() - SHOWN), s.log.size()))), look.under(8));
        foot.addView(look.primary(words(R.string.copy_log), () -> copy(s)));
    }

    private TextView mono(String what) {
        TextView t = look.text(what, 13, R.color.text);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        return t;
    }

    private void copy(Snapshot s) {
        String all;
        try {
            all = Report.state(this, s) + "\n"
                    + String.join("\n", engine().journal.lines(Integer.MAX_VALUE));
        } catch (IOException e) {
            say(e.toString());
            return;
        }
        getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText(getString(R.string.app_name), all));
        say(words(R.string.copied));
    }
}
