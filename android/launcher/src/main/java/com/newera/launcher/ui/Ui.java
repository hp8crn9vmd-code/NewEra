package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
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

/** Small view helpers. The UI is built in code so it can follow the head unit's live size. */
public final class Ui {
    private Ui() {}

    /** Minimum touch target for every interactive control (audit). */
    public static final int MIN_TOUCH_DP = 48;
    /** The slightly rounded corner of a box: the main button, Close, an empty place, a message. */
    public static final int RADIUS_DP = 6;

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
        if (id == R.color.nl_line) return palette.line();
        if (id == R.color.nl_text) return palette.text();
        if (id == R.color.nl_text_muted) return palette.textMuted();
        if (id == R.color.nl_accent) return palette.accent();
        if (id == R.color.nl_on_accent) return palette.onAccent();
        return context.getColor(id);
    }

    /** The theme of the active palette, for dialogs and menus. To be set before the first view is made. */
    public static int theme() {
        return palette == com.newera.launcher.core.Palette.LIGHT ? R.style.NlTheme_NewEraLauncher_Light : R.style.NlTheme_NewEraLauncher;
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

    /** One picture turns into another, at once under reduced motion. */
    public static void changeIcon(ImageButton button, int icon) {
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

    /** A fine line between two parts of the screen, one physical pixel at least. */
    public static int hairline(Context context) { return Math.max(1, dp(context, 1)); }

    private static final android.graphics.Paint LINE = new android.graphics.Paint();

    public static void line(android.graphics.Canvas canvas, Context context, int x, int y, int length, boolean down) {
        LINE.setColor(palette.line());
        int thick = hairline(context);
        canvas.drawRect(x, y, down ? x + thick : x + length, down ? y + length : y + thick, LINE);
    }

    /** A small square like the one before an entry of a list: orange when it is the one that counts, else empty. */
    public static Drawable box(Context context, boolean filled) {
        GradientDrawable box = rounded(filled ? palette.accent() : 0, dp(context, RADIUS_DP));
        if (!filled) box.setStroke(Math.max(2, dp(context, 2)), palette.textMuted());
        return box;
    }

    /** A button of the bar that is such a box; the finger may touch the whole cell. */
    public static Drawable boxButton(Context context, boolean filled, int marginDp) {
        int margin = dp(context, marginDp);
        return new RippleDrawable(ColorStateList.valueOf(filled ? 0x33000000 : palette.press()),
                new Square(box(context, filled), margin), new Square(rounded(0xffffffff, dp(context, RADIUS_DP)), margin));
    }

    /** Shows what the knob or a keyboard chose, around a box. */
    public static Drawable boxFocus(Context context, int marginDp) {
        GradientDrawable ring = rounded(0, dp(context, RADIUS_DP + 4));
        ring.setStroke(dp(context, 3), palette.text());
        return new Square(focused(ring), dp(context, marginDp - 6));
    }

    /** Shows what the knob or a keyboard chose: a frame inside the edge. */
    public static Drawable focusRing(Context context) {
        return new android.graphics.drawable.InsetDrawable(focused(ring(context)), dp(context, 5));
    }

    private static GradientDrawable ring(Context context) {
        GradientDrawable ring = rounded(0, dp(context, RADIUS_DP));
        ring.setStroke(dp(context, 3), palette.text());
        return ring;
    }

    private static Drawable focused(Drawable ring) {
        android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},ring);
        states.addState(new int[]{},new android.graphics.drawable.ColorDrawable(0));
        return states;
    }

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

    public static Drawable dockControl(Context context) {
        return new android.graphics.drawable.LayerDrawable(new Drawable[]{pressable(0), focusRing(context)});
    }

    /** Lies over the tile that the knob or a keyboard chose. For a finger the tile itself answers. */
    public static Drawable tileSelector(Context context) {
        android.graphics.drawable.StateListDrawable selector=new android.graphics.drawable.StateListDrawable();
        selector.addState(new int[]{android.R.attr.state_pressed},new android.graphics.drawable.ColorDrawable(0));
        selector.addState(new int[]{},new android.graphics.drawable.InsetDrawable(ring(context),dp(context,5)));
        return selector;
    }

    /** A flat part of the page that answers a touch in the ink. */
    public static Drawable pressable(float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(palette.press()), null, rounded(0xffffffff, radiusPx));
    }

    private static Typeface regular, bold;

    /** Barlow has two weights here: names and the time are bold, everything else is regular. */
    public static Typeface font(Context context, boolean strong) {
        if (regular == null) {
            regular = context.getResources().getFont(R.font.nl_barlow_regular);
            bold = context.getResources().getFont(R.font.nl_barlow_bold);
        }
        return strong ? bold : regular;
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
        button.setBackground(pressable(dp(context, RADIUS_DP)));
        button.setContentDescription(context.getString(labelId));
        button.setTooltipText(context.getString(labelId));
        int pad = dp(context, 10);
        button.setPadding(pad, pad, pad, pad);
        button.setMinimumWidth(dp(context, MIN_TOUCH_DP));
        button.setMinimumHeight(dp(context, MIN_TOUCH_DP));
        return button;
    }

    public static void setActive(ImageButton button, boolean active) {
        button.setSelected(active);
        button.setForeground(active ? new Mark(button.getContext()) : null);
    }

    /** A short thick line at the lower edge: this is the one that you see. */
    static final class Mark extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint();
        private final int width, height;
        Mark(Context context) {
            paint.setColor(palette.text());
            width = dp(context, 34);
            height = dp(context, 4);
        }
        @Override public void draw(android.graphics.Canvas canvas) {
            float left = getBounds().exactCenterX() - width / 2f;
            canvas.drawRect(left, getBounds().bottom - height, left + width, getBounds().bottom, paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    public static void visible(View view, boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }
}
