package io.nebulosa.smsbymail;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/**
 * The circle of a switch: small when off, large when on. It is half as wide as the track, because
 * Switch never makes a track narrower than two of them, and draws the circle off its own centre.
 */
final class Knob extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Look look;
    private boolean on;

    Knob(Look look) {
        this.look = look;
    }

    @Override
    public int getIntrinsicWidth() {
        return look.dp(26);
    }

    @Override
    public int getIntrinsicHeight() {
        return look.dp(32);
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean now = false;
        for (int s : state) {
            now |= s == android.R.attr.state_checked;
        }
        boolean changed = now != on;
        on = now;
        invalidateSelf();
        return changed;
    }

    @Override
    public void draw(Canvas canvas) {
        paint.setColor(look.color(on ? R.color.on_primary : R.color.muted));
        canvas.drawCircle(getBounds().left + look.dp(on ? 10 : 16), getBounds().exactCenterY(),
                look.dp(on ? 12 : 8), paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
    }

    @Override
    @SuppressWarnings("deprecation") // Abstract in Drawable, so it has to be here.
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
