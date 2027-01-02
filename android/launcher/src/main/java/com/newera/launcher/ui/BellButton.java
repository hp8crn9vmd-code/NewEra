package com.newera.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;

import com.newera.launcher.R;
import com.newera.launcher.core.Palette;

/**
 * The bell of the dock. Its number says how many notifications wait. It shines as long as one of them has not been looked
 * at, and the bell rings once when one comes.
 */
public final class BellButton extends ImageButton {
    private static final int MOST = 9;
    private static final float RADIUS_DP = 10, TEXT_DP = 13, GAP_DP = 2, SWING = 16;
    private static final long RING_MS = 900;

    private final Palette colors;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private ValueAnimator ring;
    private float angle;
    private int count;
    private boolean fresh;
    /** The bar can be larger or smaller than usual, and so is the number. */
    private float size = 1f;

    public BellButton(Context context, Palette colors) {
        super(context);
        this.colors = colors;
        density = context.getResources().getDisplayMetrics().density;
        setImageResource(R.drawable.nl_bell);
        setImageTintList(android.content.res.ColorStateList.valueOf(colors.text()));
        setScaleType(ScaleType.FIT_CENTER);
        paint.setTypeface(Ui.font(context, true));
        paint.setTextAlign(Paint.Align.CENTER);
        say();
    }

    public void setSize(float value) { if (size != value) { size = value; invalidate(); } }

    /** @param waiting how many there are. @param news one of them has not been looked at */
    public void show(int waiting, boolean news) {
        if (count == waiting && fresh == news) return;
        boolean came = news && (!fresh || waiting > count);
        count = waiting;
        fresh = news;
        say();
        invalidate();
        if (came) ring();
    }

    private void say() {
        String name = getContext().getString(fresh ? R.string.nl_dock_notifications_new : R.string.nl_dock_notifications);
        setContentDescription(count > 0 ? name + ", " + count : name);
        setTooltipText(name);
    }

    private void ring() {
        if (Ui.motionReduced() || !isShown()) return;
        if (ring != null) ring.cancel();
        ring = ValueAnimator.ofFloat(0, 1);
        ring.setDuration(RING_MS);
        ring.setInterpolator(new LinearInterpolator());
        ring.addUpdateListener(at -> {
            float done = (float) at.getAnimatedValue();
            // Three swings that become smaller.
            angle = done >= 1 ? 0 : (float) Math.sin(done * 6 * Math.PI) * SWING * (1 - done);
            invalidate();
        });
        ring.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (ring != null) ring.cancel();
        angle = 0;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        int inside = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(), getHeight() - getPaddingTop() - getPaddingBottom());
        float x = (getPaddingLeft() + getWidth() - getPaddingRight()) / 2f, y = (getPaddingTop() + getHeight() - getPaddingBottom()) / 2f;
        canvas.save();
        if (angle != 0) canvas.rotate(angle, x, y - inside * .38f);
        super.onDraw(canvas);
        canvas.restore();
        if (count <= 0) return;
        float unit = density * size, radius = Math.min(RADIUS_DP * unit, inside * .42f);
        String said = count > MOST ? MOST + "+" : String.valueOf(count);
        float half = said.length() > 1 ? radius * 1.35f : radius;
        x += inside * .44f;
        y -= inside * .36f;
        // A dark line around it keeps the number apart from the bell.
        paint.setColor(colors.bg());
        float gap = GAP_DP * unit;
        canvas.drawRoundRect(x - half - gap, y - radius - gap, x + half + gap, y + radius + gap, radius + gap, radius + gap, paint);
        paint.setColor(fresh ? colors.accent() : colors.surfaceHigh());
        canvas.drawRoundRect(x - half, y - radius, x + half, y + radius, radius, radius, paint);
        paint.setColor(fresh ? colors.onAccent() : colors.text());
        paint.setTextSize(radius * TEXT_DP / RADIUS_DP);
        canvas.drawText(said, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }
}
