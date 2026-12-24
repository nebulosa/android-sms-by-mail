package io.nebulosa.smsbymail;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The pieces every screen is made of. Sizes in dp and, for text, sp. */
final class Look {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Context c;

    Look(Context c) {
        this.c = c;
    }

    int dp(float n) {
        return Math.round(n * c.getResources().getDisplayMetrics().density);
    }

    int color(int id) {
        return c.getColor(id);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    /** Takes the room the others leave in a row. */
    LinearLayout.LayoutParams rest() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }

    LinearLayout.LayoutParams under(int gap) {
        LinearLayout.LayoutParams p = size(MATCH, WRAP);
        p.topMargin = dp(gap);
        return p;
    }

    TextView text(CharSequence what, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(what);
        t.setTextSize(sp);
        t.setTextColor(color(color));
        return t;
    }

    TextView medium(CharSequence what, int sp, int color) {
        TextView t = text(what, sp, color);
        t.setTypeface(MEDIUM);
        return t;
    }

    TextView title(CharSequence what) {
        TextView t = text(what, 27, R.color.text);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setAccessibilityHeading(true);
        return t;
    }

    ImageView icon(int drawable, int dp, int color) {
        ImageView i = new ImageView(c);
        i.setImageDrawable(c.getDrawable(drawable));
        i.setImageTintList(ColorStateList.valueOf(color(color)));
        // It grows with the text beside it.
        int px = Math.round(dp(dp) * Math.min(1.3f, c.getResources().getConfiguration().fontScale));
        i.setLayoutParams(size(px, px));
        return i;
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color(color));
        g.setCornerRadius(dp(radius));
        return g;
    }

    /** Only the edge: for what is off or not here. */
    GradientDrawable outline(float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setStroke(dp(1.5f), color(R.color.line));
        g.setCornerRadius(dp(radius));
        return g;
    }

    void tappable(View v, Drawable back, float radius, Runnable action) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(color(R.color.line)), back,
                round(R.color.line, radius)));
        v.setOnClickListener(x -> action.run());
    }

    private TextView button(CharSequence what, int back, int text, Runnable action) {
        TextView b = medium(what, 17, text);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(54));
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setAccessibilityDelegate(new AsButton());
        tappable(b, back == 0 ? null : round(back, 27), 27, action);
        return b;
    }

    /** The one thing to do on a screen. */
    TextView primary(CharSequence what, Runnable action) {
        return button(what, R.color.primary, R.color.on_primary, action);
    }

    TextView plain(CharSequence what, Runnable action) {
        return button(what, 0, R.color.primary, action);
    }

    /** On the red strip. */
    TextView urgent(CharSequence what, Runnable action) {
        return button(what, R.color.bad_text, R.color.bad_back, action);
    }

    TextView link(CharSequence what, Runnable action) {
        TextView t = medium(what, 16, R.color.primary);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(dp(48));
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setAccessibilityDelegate(new AsButton());
        tappable(t, null, 12, action);
        return t;
    }

    private static final class AsButton extends View.AccessibilityDelegate {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host,
                android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName("android.widget.Button");
        }
    }

    /** A white card that holds rows, with a line between them. */
    LinearLayout group() {
        LinearLayout g = column();
        g.setBackground(round(R.color.surface, 18));
        g.setClipToOutline(true);
        GradientDrawable line = new GradientDrawable();
        line.setColor(color(R.color.line));
        line.setSize(0, dp(1));
        g.setDividerDrawable(line);
        g.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        return g;
    }

    /** Icon, a name, what there is to say about it, and something at the end (or null). */
    LinearLayout item(int icon, int tint, CharSequence name, CharSequence about, View end,
            Runnable action) {
        LinearLayout r = row();
        r.setPadding(dp(16), dp(13), dp(16), dp(13));
        r.setMinimumHeight(dp(56));
        if (icon != 0) {
            r.addView(icon(icon, 24, tint));
        }
        LinearLayout t = column();
        t.addView(medium(name, 17, R.color.text));
        if (about != null) {
            t.addView(text(about, 15, R.color.muted));
        }
        LinearLayout.LayoutParams p = rest();
        p.setMarginStart(icon == 0 ? 0 : dp(14));
        p.setMarginEnd(end == null ? 0 : dp(14));
        r.addView(t, p);
        if (end != null) {
            r.addView(end);
        }
        if (action != null) {
            tappable(r, null, 0, action);
        }
        return r;
    }

    TextView section(CharSequence what) {
        TextView t = medium(what, 15, R.color.muted);
        t.setPadding(dp(8), dp(4), dp(8), 0);
        t.setAccessibilityHeading(true);
        return t;
    }

    /** An icon and a sentence. */
    LinearLayout point(int icon, CharSequence what) {
        LinearLayout r = row();
        r.setGravity(Gravity.TOP);
        r.addView(icon(icon, 24, R.color.primary));
        LinearLayout.LayoutParams p = rest();
        p.setMarginStart(dp(14));
        r.addView(text(what, 17, R.color.text), p);
        return r;
    }

    /** A coloured box with a title and a sentence. */
    LinearLayout banner(int icon, int back, int front, CharSequence title, CharSequence what) {
        LinearLayout b = column();
        b.setBackground(round(back, 18));
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        headline(b, icon, front, title, 18, 8);
        if (what != null) {
            b.addView(text(what, 16, front), under(6));
        }
        return b;
    }

    void headline(LinearLayout to, int icon, int front, CharSequence title, int sp, int gap) {
        LinearLayout h = row();
        h.addView(icon(icon, 24, front));
        TextView t = text(title, sp, front);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setAccessibilityHeading(true);
        LinearLayout.LayoutParams p = rest();
        p.setMarginStart(dp(gap));
        h.addView(t, p);
        to.addView(h);
    }
}
