package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import com.newera.launcher.R;

/** Small view helpers. The UI is built in code so it can follow the head unit's live size. */
public final class Ui {
    private Ui() {}

    /** Minimum touch target for every interactive control (audit). */
    public static final int MIN_TOUCH_DP = 48;
    /** One corner for every card of the launcher. */
    public static final int CARD_RADIUS_DP = 22;

    /** Announce a custom clickable view as a button, optionally naming what a tap does. */
    public static void asButton(View view, CharSequence clickLabel) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
                if (clickLabel != null) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, clickLabel));
            }
        });
    }

    public static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    private static com.newera.launcher.core.Palette palette = com.newera.launcher.core.Palette.DARK;

    /** The active palette for views built from now on. */
    public static void setPalette(com.newera.launcher.core.Palette value) { palette = value; }
    public static com.newera.launcher.core.Palette palette() { return palette; }

    /** Palette colors by resource id; other ids come from resources. */
    public static int color(Context context, int id) {
        if (id == R.color.nl_bg) return palette.bg();
        if (id == R.color.nl_surface) return palette.surface();
        if (id == R.color.nl_surface_high) return palette.surfaceHigh();
        if (id == R.color.nl_outline) return palette.outline();
        if (id == R.color.nl_text) return palette.text();
        if (id == R.color.nl_text_muted) return palette.textMuted();
        if (id == R.color.nl_accent) return palette.accent();
        if (id == R.color.nl_accent_dim) return palette.accentDim();
        return context.getColor(id);
    }

    /** Window background and system bar colors for the active palette. */
    public static void applyWindow(android.view.Window window) {
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(palette.bg()));
        window.setStatusBarColor(palette.bg());
        window.setNavigationBarColor(palette.bg());
    }

    public static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radiusPx);
        return shape;
    }

    /** A quiet opaque canvas that remains readable under every local card, without blur capture. */
    public static Drawable workspaceBackdrop(Context context) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                palette.backdrop());
    }

    private static boolean motionReduced = com.newera.launcher.core.MotionPolicy.DEFAULT_REDUCED;

    /** Apply the reduced-motion decision to new views and to marked views under root. */
    public static void setMotionReduced(View root, boolean reduced) {
        motionReduced = reduced;
        if (root != null) applyMotion(root);
    }

    private static void applyMotion(View view) {
        if (Boolean.TRUE.equals(view.getTag(R.id.nl_motion_feedback))) installFeedback(view);
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) applyMotion(group.getChildAt(i));
    }

    /** Finite icon feedback only. The parent's hit rectangle never moves.
     * Framework animators honor the system animation duration scale. Removed under reduced motion. */
    public static void iconFeedback(View icon) {
        icon.setDuplicateParentStateEnabled(true);
        icon.setTag(R.id.nl_motion_feedback, Boolean.TRUE);
        installFeedback(icon);
    }

    private static void installFeedback(View icon) {
        if (motionReduced) {
            icon.setStateListAnimator(null);
            icon.setScaleX(1f);
            icon.setScaleY(1f);
            return;
        }
        android.animation.StateListAnimator states = new android.animation.StateListAnimator();
        states.addState(new int[]{android.R.attr.state_enabled,android.R.attr.state_pressed},
                scaleAnimator(icon,.94f,90));
        states.addState(new int[]{},scaleAnimator(icon,1f,140));
        icon.setStateListAnimator(states);
    }

    private static android.animation.Animator scaleAnimator(View icon,float scale,long millis) {
        var animation=android.animation.ObjectAnimator.ofPropertyValuesHolder(icon,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,scale),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,scale));
        animation.setDuration(millis);
        animation.setInterpolator(new android.view.animation.DecelerateInterpolator());
        return animation;
    }

    /** Static glass-like material: bounded gradient and edge highlight, no live blur or frame loop. */
    public static Drawable glass(Context context, float radiusDp) {
        GradientDrawable material = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                palette.glass());
        material.setCornerRadius(dp(context, radiusDp));
        material.setStroke(Math.max(1, dp(context, 1)), palette.glassStroke());
        return material;
    }

    /** Static, low-contrast dock material; no blur capture or continuously running animation. */
    public static Drawable dockGlass(Context context, boolean vertical) {
        GradientDrawable glass = new GradientDrawable(vertical ? GradientDrawable.Orientation.LEFT_RIGHT
                : GradientDrawable.Orientation.TOP_BOTTOM,
                palette.dock());
        glass.setCornerRadius(dp(context,14));
        glass.setStroke(Math.max(1,dp(context,1)),palette.dockStroke());
        return glass;
    }

    public static Drawable dockControl(Context context) {
        float radius=dp(context,12);
        android.graphics.drawable.StateListDrawable fill=new android.graphics.drawable.StateListDrawable();
        fill.addState(new int[]{android.R.attr.state_selected},rounded(0x2497b6d0,radius));
        fill.addState(new int[]{android.R.attr.state_focused},rounded(0x3297b6d0,radius));
        fill.addState(new int[]{},rounded(0x00000000,radius));
        // The surface keeps clear of the edges of the bar. The target is the whole cell.
        int inset=dp(context,5);
        return new RippleDrawable(ColorStateList.valueOf(color(context,R.color.nl_accent_dim)),
                new android.graphics.drawable.InsetDrawable(fill,inset),
                new android.graphics.drawable.InsetDrawable(rounded(0xffffffff,radius),inset));
    }

    /** Shows the tile that the knob or a keyboard chose. For a finger the tile itself answers. */
    public static Drawable tileSelector(Context context) {
        android.graphics.drawable.StateListDrawable selector=new android.graphics.drawable.StateListDrawable();
        selector.addState(new int[]{android.R.attr.state_pressed},rounded(0x00000000,0));
        selector.addState(new int[]{},rounded(0x3297b6d0,dp(context,18)));
        return selector;
    }

    public static Drawable glassPressable(Context context, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(color(context, R.color.nl_accent_dim)),
                glass(context, radiusDp), rounded(0xffffffff, dp(context, radiusDp)));
    }

    /** Background with a touch ripple; mask matches the rounded shape. */
    public static Drawable pressable(Context context, int fillColor, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(color(context, R.color.nl_accent_dim)),
                fillColor == 0 ? null : rounded(fillColor, radiusPx), rounded(0xffffffff, radiusPx));
    }

    public static TextView text(Context context, CharSequence value, float sp, boolean bold, int colorId) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color(context, colorId));
        view.setIncludeFontPadding(false);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    public static ImageButton iconButton(Context context, int icon, int labelId) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(color(context, R.color.nl_text)));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        button.setBackground(pressable(context, 0, dp(context, 14)));
        button.setContentDescription(context.getString(labelId));
        button.setTooltipText(context.getString(labelId));
        int pad = dp(context, 10);
        button.setPadding(pad, pad, pad, pad);
        button.setMinimumWidth(dp(context, MIN_TOUCH_DP));
        button.setMinimumHeight(dp(context, MIN_TOUCH_DP));
        return button;
    }

    public static void setActive(ImageButton button, boolean active) {
        Context context = button.getContext();
        button.setImageTintList(ColorStateList.valueOf(color(context, active ? R.color.nl_accent : R.color.nl_text)));
        button.setSelected(active);
    }

    public static TextView pill(Context context, CharSequence value) {
        TextView view = text(context, value, 15, true, R.color.nl_text);
        view.setGravity(Gravity.CENTER);
        int h = dp(context, 18), v = dp(context, 12);
        view.setPadding(h, v, h, v);
        view.setBackground(pressable(context, color(context, R.color.nl_surface_high), dp(context, 24)));
        view.setMinHeight(dp(context, MIN_TOUCH_DP));
        view.setMinWidth(dp(context, MIN_TOUCH_DP));
        asButton(view, null);
        return view;
    }

    public static void visible(View view, boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }
}
