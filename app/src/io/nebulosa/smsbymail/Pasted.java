package io.nebulosa.smsbymail;

import android.content.ClipData;
import android.content.ClipboardManager;

import io.nebulosa.smsbymail.core.Config;

/** A whole settings text (see docs/setup.md) that someone sent and the person copied. */
final class Pasted {
    private Pasted() {}

    /** These settings with the copied ones over them, or null after saying why not. */
    static Config over(Screen screen, Config settings) {
        ClipData data = screen.getSystemService(ClipboardManager.class).getPrimaryClip();
        String text = data == null || data.getItemCount() == 0 ? ""
                : data.getItemAt(0).coerceToText(screen).toString();
        if (text.trim().isEmpty()) {
            screen.say(screen.words(R.string.nothing_copied));
            return null;
        }
        try {
            return settings.edited(text);
        } catch (Config.BadConfig e) {
            screen.say(screen.words(R.string.bad_line, e.line, e.text(screen.engine().texts)));
            return null;
        }
    }

    /** It holds the password. */
    static void forget(Screen screen) {
        screen.getSystemService(ClipboardManager.class).clearPrimaryClip();
    }
}
