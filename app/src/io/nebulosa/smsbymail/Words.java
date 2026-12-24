package io.nebulosa.smsbymail;

import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;
import android.text.Html;
import android.text.TextUtils;

import io.nebulosa.smsbymail.core.Texts;

/** The app's texts in the phone's language, with the name of the app put in. */
final class Words {
    private Words() {}

    /**
     * The language chosen for this app alone, or the phone's. Android does not always give it to a
     * process that an SMS started, nor to the screens opened in it later, so it is asked for.
     */
    static LocaleList language(Context c) {
        LocaleManager languages = c.getSystemService(LocaleManager.class);
        LocaleList chosen = languages.getApplicationLocales();
        return chosen.isEmpty() ? languages.getSystemLocales() : chosen;
    }

    /** For mails and errors, which are written with no screen open. */
    static Context spoken(Context app) {
        Configuration c = new Configuration(app.getResources().getConfiguration());
        c.setLocales(language(app));
        return app.createConfigurationContext(c);
    }

    static String get(Context c, int id, Object... args) {
        return fill(c, c.getString(id), args);
    }

    static String count(Context c, int id, int n) {
        return fill(c, c.getResources().getQuantityText(id, n).toString(), n);
    }

    /** A text with {@code <b>} in it; the arguments are plain text. */
    static CharSequence bold(Context c, int id, String... args) {
        Object[] safe = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            safe[i] = TextUtils.htmlEncode(args[i]);
        }
        return Html.fromHtml(get(c, id, safe), Html.FROM_HTML_MODE_COMPACT);
    }

    static String fill(Context c, String text, Object... args) {
        String s = text.replace(Texts.APP, c.getString(R.string.app_name));
        return args.length == 0 ? s : String.format(s, args);
    }
}
