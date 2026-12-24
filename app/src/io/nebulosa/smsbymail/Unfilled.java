package io.nebulosa.smsbymail;

import android.content.Context;
import android.view.View;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;

/**
 * What is chosen instead of typed. Android offers these to a password manager as well, as soon as
 * one of them has the focus of a keyboard, and the whole screen goes with it. As in {@link Field},
 * a view with nothing to fill in is never offered, so no screen uses the plain ones of Android.
 */
final class Unfilled {
    private Unfilled() {}

    static final class Check extends CheckBox {
        Check(Context c) {
            super(c);
        }

        @Override
        public int getAutofillType() {
            return View.AUTOFILL_TYPE_NONE;
        }
    }

    static final class Toggle extends Switch {
        Toggle(Context c) {
            super(c);
        }

        @Override
        public int getAutofillType() {
            return View.AUTOFILL_TYPE_NONE;
        }
    }

    static final class Choice extends RadioButton {
        Choice(Context c) {
            super(c);
        }

        @Override
        public int getAutofillType() {
            return View.AUTOFILL_TYPE_NONE;
        }
    }

    static final class Choices extends RadioGroup {
        Choices(Context c) {
            super(c);
        }

        @Override
        public int getAutofillType() {
            return View.AUTOFILL_TYPE_NONE;
        }
    }
}
