package io.nebulosa.smsbymail;

import android.os.Bundle;

/** The mail server, after the first run. */
public final class ServerActivity extends Screen {
    private ServerForm form;
    private String[] draft;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        draft = state == null ? null : state.getStringArray("server");
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (form != null) {
            state.putStringArray("server", form.draft());
        }
    }

    @Override
    void build(Snapshot s) {
        top(words(R.string.s_smtp), true, 0, 0, null);
        margins(16, 0);
        if (form == null) {
            form = new ServerForm(this, s.configOrEmpty(), draft, saved -> finish());
        }
        form.show();
    }
}
