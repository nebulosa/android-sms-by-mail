package io.nebulosa.smsbymail;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

/**
 * Where something is typed. Nobody else is to keep it: often the phone is someone else's, and its
 * password manager would put the password of the mail server in that person's account.
 */
final class Field extends EditText {
    Field(Context c) {
        super(c);
        setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        setImeOptions(getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        // Android would keep what is typed, the password too, outside the app.
        setSaveEnabled(false);
    }

    /**
     * From Android 14 "not important for autofill" is only a hint, and a password manager may be
     * asked all the same. A view with nothing to fill in is never offered to it.
     */
    @Override
    public int getAutofillType() {
        return View.AUTOFILL_TYPE_NONE;
    }
}
