package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.core.Palette;

/** Small view helpers. The UI is built in code so it can follow the head unit's live size. */
public final class Ui {
    private Ui() {}

    /** Minimum touch target for every interactive control (audit). */
    public static final int MIN_TOUCH_DP = 48;
    /** One corner for every card, another for the buttons and messages. */
    public static final int CARD_RADIUS_DP = 26, RADIUS_DP = 18;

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
        if (id == R.color.nl_on_accent) return palette.onAccent();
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

    public static ProjectionGlass projectionPanel(Context context, Palette colors, float radiusDp) {
        return projectionPanel(context, colors, radiusDp, 0);
    }

    /** @param tint the color of the icon on this glass, 0 for none */
    public static ProjectionGlass projectionPanel(Context context, Palette colors, float radiusDp, int tint) {
        return new ProjectionGlass(colors, dp(context, radiusDp), Math.max(1, dp(context, 1)), tint);
    }

    /** Glass that answers a finger. */
    static Drawable pressableGlass(Context context, Palette colors, ProjectionGlass glass, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(colors.accentDim()), glass, rounded(-1, dp(context, radiusDp)));
    }

    /** A hairline between two groups of buttons. It fades at both ends, so it never looks like a frame. */
    public static View separator(Context context, Palette colors, boolean upright) {
        View line = new View(context);
        int light = colors.text() & 0xffffff;
        line.setBackground(new android.graphics.drawable.GradientDrawable(upright
                ? android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
                : android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{light, light | 0x66000000, light}));
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return line;
    }

    /** A button that lies on glass: nothing until it is touched. */
    public static Drawable pill(Context context, Palette colors) {
        return new RippleDrawable(ColorStateList.valueOf(colors.accentDim()), null, rounded(-1, dp(context, 20)));
    }

    /** Whole rows fill the page, so only this thin bar tells that there are more. */
    public static void thinScrollBar(View list, Palette colors) {
        list.setVerticalScrollBarEnabled(true);
        list.setScrollbarFadingEnabled(false);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.setScrollBarSize(dp(list.getContext(), 4));
        list.setVerticalScrollbarTrackDrawable(null);
        list.setVerticalScrollbarThumbDrawable(rounded(colors.outline(), dp(list.getContext(), 2)));
    }

    public static Drawable projectionButton(Context context, Palette colors, float radiusDp) {
        return pressableGlass(context, colors, projectionPanel(context, colors, radiusDp, 0), radiusDp);
    }

    public static int mix(int from, int to, float fraction) {
        return Color.rgb(Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * fraction),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * fraction),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * fraction));
    }

    private static boolean motionReduced = com.newera.launcher.core.MotionPolicy.DEFAULT_REDUCED;

    static boolean motionReduced() { return motionReduced; }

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

    /** One picture turns into another, at once under reduced motion. */
    public static void changeIcon(android.widget.ImageView button, int icon) {
        button.animate().cancel();
        button.setScaleX(1f);
        button.setScaleY(1f);
        button.setAlpha(1f);
        if (motionReduced || !button.isShown()) { button.setImageResource(icon); return; }
        button.animate().scaleX(.6f).scaleY(.6f).alpha(0f).setDuration(90).withEndAction(() -> {
            button.setImageResource(icon);
            button.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(130);
        });
    }

    /** Shows what the knob or a keyboard chose: a ring inside the edge. */
    public static Drawable focusRing(Context context, float radiusDp) { return focusRing(context, radiusDp, palette); }

    public static Drawable focusRing(Context context, float radiusDp, Palette colors) {
        return focused(ring(context, radiusDp, colors));
    }

    private static GradientDrawable ring(Context context, float radiusDp) { return ring(context, radiusDp, palette); }

    private static GradientDrawable ring(Context context, float radiusDp, Palette colors) {
        GradientDrawable ring = rounded(0, dp(context, radiusDp));
        ring.setStroke(dp(context, 3), colors.accent());
        return ring;
    }

    private static Drawable focused(Drawable ring) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, ring);
        states.addState(new int[]{}, rounded(0, 0));
        return states;
    }

    /** The same ring, for what the driver has picked up. */
    static Drawable markRing(Context context, float radiusDp) { return ring(context, radiusDp, palette); }

    /** Keeps its picture square and in the middle, whatever the bar measures. */
    private static final class Square extends android.graphics.drawable.InsetDrawable {
        private final int margin;
        Square(Drawable picture,int margin) { super(picture,0); this.margin=margin; }
        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            int side=Math.min(bounds.width(),bounds.height())-2*margin;
            int x=(bounds.width()-side)/2,y=(bounds.height()-side)/2;
            if (getDrawable()!=null) getDrawable().setBounds(bounds.left+x,bounds.top+y,bounds.left+x+side,bounds.top+y+side);
        }
    }

    /** The open apps and the smaller buttons. The one in use stands on a surface. */
    public static Drawable dockControl(Context context) {
        float radius = dp(context, RADIUS_DP);
        android.graphics.drawable.StateListDrawable fill = new android.graphics.drawable.StateListDrawable();
        fill.addState(new int[]{android.R.attr.state_focused}, ring(context, RADIUS_DP));
        fill.addState(new int[]{android.R.attr.state_selected}, projectionPanel(context, palette, RADIUS_DP));
        fill.addState(new int[]{}, rounded(0, radius));
        // The surface keeps clear of the edges of the bar. The target is the whole cell.
        int margin = dp(context, 6);
        return new RippleDrawable(ColorStateList.valueOf(palette.accentDim()),
                new Square(fill, margin), new Square(rounded(0xffffffff, radius), margin));
    }

    /**
     * The button that ends something: a red plate, seen at a glance and like no other button. While there is nothing to
     * end it is a quiet outline at the same place.
     */
    public static Drawable endControl(Context context) {
        float radius = dp(context, 16);
        boolean night = com.newera.launcher.core.Palette.NIGHT.id().equals(palette.id());
        int red = mix(palette.bg(), com.newera.launcher.core.Palette.DANGER_FILL, night ? .78f : 1f);
        GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{mix(red, 0xffffffff, .10f), red});
        plate.setCornerRadius(radius);
        GradientDrawable chosen = (GradientDrawable) plate.getConstantState().newDrawable().mutate();
        chosen.setStroke(dp(context, 3), palette.accent());
        GradientDrawable idle = rounded(0, radius);
        idle.setStroke(Math.max(1, dp(context, 1)), mix(palette.surface(), palette.outline(), .45f));
        android.graphics.drawable.StateListDrawable fill = new android.graphics.drawable.StateListDrawable();
        fill.addState(new int[]{-android.R.attr.state_enabled}, idle);
        fill.addState(new int[]{android.R.attr.state_focused}, chosen);
        fill.addState(new int[]{}, plate);
        int margin = dp(context, 11);
        return new RippleDrawable(ColorStateList.valueOf(0x55ffffff), new Square(fill, margin), new Square(rounded(0xffffffff, radius), margin));
    }

    /** Shows the tile that the knob or a keyboard chose. For a finger the tile itself answers. */
    public static Drawable tileSelector(Context context) {
        android.graphics.drawable.StateListDrawable selector = new android.graphics.drawable.StateListDrawable();
        selector.addState(new int[]{android.R.attr.state_pressed}, rounded(0, 0));
        selector.addState(new int[]{}, ring(context, 18));
        return selector;
    }

    /** Background with a touch ripple; mask matches the rounded shape. */
    public static Drawable pressable(Context context, int fillColor, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(palette.accentDim()),
                fillColor == 0 ? null : rounded(fillColor, radiusPx), rounded(0xffffffff, radiusPx));
    }

    private static Typeface plain, strong;

    /** Golos Text in two weights: names, the time and titles are strong, everything else is regular. */
    public static Typeface font(Context context, boolean bold) {
        if (plain == null) {
            Typeface family = context.getResources().getFont(R.font.nl_text);
            strong = Typeface.create(family, 600, false);
            plain = Typeface.create(family, 400, false);
        }
        return bold ? strong : plain;
    }

    public static TextView text(Context context, CharSequence value, float sp, boolean bold, int colorId) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color(context, colorId));
        view.setIncludeFontPadding(false);
        view.setTypeface(font(context, bold));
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

    public static void visible(View view, boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }
}
