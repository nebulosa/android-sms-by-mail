package io.nebulosa.smsbymail;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Sim;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** From the bottom of the screen: who gets the SMS of a SIM. */
final class AddressSheet {
    private AddressSheet() {}

    // setDecorFitsSystemWindows: from Android 15 this is how windows are, and Android 14 needs it.
    @SuppressWarnings("deprecation")
    static void show(Screen screen, Config config, Sim sim, List<String> current) {
        Look look = screen.look;
        Set<String> offered = new LinkedHashSet<>(config.addresses());
        offered.addAll(current);

        LinearLayout box = look.column();
        GradientDrawable back = look.round(R.color.surface, 0);
        float r = look.dp(26);
        back.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        box.setBackground(back);
        box.setPadding(look.dp(22), look.dp(12), look.dp(22), look.dp(16));
        View grab = new View(screen);
        grab.setBackground(look.round(R.color.muted, 2));
        LinearLayout.LayoutParams g = look.size(look.dp(36), look.dp(4));
        g.gravity = Gravity.CENTER_HORIZONTAL;
        g.bottomMargin = look.dp(12);
        box.addView(grab, g);
        TextView title = look.medium(screen.words(R.string.who_gets, sim.slot + 1), 22,
                R.color.text);
        title.setAccessibilityHeading(true);
        box.addView(title);

        List<CheckBox> checks = new ArrayList<>();
        for (String address : offered) {
            CheckBox c = new Unfilled.Check(screen);
            c.setText(address);
            c.setTag(address);
            c.setTextSize(17);
            c.setTextColor(look.color(R.color.text));
            c.setButtonTintList(ColorStateList.valueOf(look.color(R.color.primary)));
            c.setMinHeight(look.dp(52));
            c.setPadding(look.dp(8), 0, 0, 0);
            c.setChecked(current.contains(address));
            checks.add(c);
            box.addView(c, look.under(0));
        }
        EditText other = new Field(screen);
        other.setHint(R.string.another_address);
        other.setTextSize(17);
        other.setTextColor(look.color(R.color.text));
        other.setHintTextColor(look.color(R.color.muted));
        other.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        LinearLayout add = look.row();
        add.setMinimumHeight(look.dp(52));
        add.addView(look.icon(R.drawable.i_plus, 24, R.color.muted));
        TextView open = look.text(screen.words(R.string.another_address), 17, R.color.text);
        LinearLayout.LayoutParams p = look.rest();
        p.setMarginStart(look.dp(14));
        add.addView(open, p);
        look.tappable(add, null, 12, () -> {
            add.setVisibility(View.GONE);
            other.setVisibility(View.VISIBLE);
            other.requestFocus();
            screen.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(other, 0);
        });
        // With nothing to tick, writing one is all there is to do.
        other.setVisibility(offered.isEmpty() ? View.VISIBLE : View.GONE);
        add.setVisibility(offered.isEmpty() ? View.GONE : View.VISIBLE);
        box.addView(add);
        box.addView(other, look.under(4));
        TextView wrong = look.text("", 15, R.color.bad_text);
        wrong.setVisibility(View.GONE);
        box.addView(wrong, look.under(4));

        Dialog dialog = new Dialog(screen, R.style.AppDialog);
        box.addView(look.primary(screen.words(R.string.save), () -> {
            List<String> to = new ArrayList<>();
            for (CheckBox c : checks) {
                if (c.isChecked()) {
                    to.add((String) c.getTag());
                }
            }
            String typed = other.getText().toString().trim();
            if (!typed.isEmpty() && !to.contains(typed)) {
                to.add(typed);
            }
            boolean bad = !typed.isEmpty() && !Config.isAddress(typed);
            if (bad || to.isEmpty()) {
                wrong.setText(bad ? R.string.bad_address : R.string.choose_one);
                wrong.setVisibility(View.VISIBLE);
                return;
            }
            if (screen.save(config.withRule(new Rule(sim.subId, sim.mccMnc, sim.name, to)))) {
                dialog.dismiss();
            }
        }), look.under(12));

        ScrollView scroll = new ScrollView(screen);
        scroll.addView(box);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(scroll);
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT);
        w.setGravity(Gravity.BOTTOM);
        w.getDecorView().setPadding(0, 0, 0, 0);
        // Down to the edge of the screen; its content stays above the system bar and the keyboard.
        // Without FLAG_LAYOUT_IN_SCREEN a dialog keeps the size of the bars for itself, and the
        // content is told that there are none.
        w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams whole = w.getAttributes();
        whole.setFitInsetsTypes(0);
        w.setAttributes(whole);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets in = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(in.left, in.top, in.right, 0);
            int bottom = look.dp(16) + in.bottom;
            if (bottom != box.getPaddingBottom()) {
                box.setPadding(look.dp(22), look.dp(12), look.dp(22), bottom);
                // A keyboard that opens may tell two heights in one pass. The window took its size
                // from the first and would leave the button under the keyboard: once more after it.
                v.post(v::requestLayout);
            }
            return insets;
        });
        dialog.show();
    }
}
