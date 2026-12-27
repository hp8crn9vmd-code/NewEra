package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.apps.UniformIcon;
import com.newera.launcher.core.IconTint;
import com.newera.launcher.core.Palette;

/**
 * One destination on Home. Wide cards anchor their content to the leading edge, with a compact
 * horizontal arrangement for short displays. The entire card remains one touch target.
 */
public final class AppCard extends ViewGroup {
    private static final int TINT_PX = 24;

    private final IconCache icons;
    private final int invitation, glyph;
    private final boolean primary;
    private boolean phone;
    private final ImageView icon;
    private final TextView name;
    private AppEntry app;
    private boolean bound;
    private boolean horizontal, anchored;
    private int inset, gap;

    /** @param invitation what an empty card offers, with its {@code glyph} */
    AppCard(Context context, IconCache icons, int invitation, int glyph, boolean primary, Runnable tap, Runnable hold) {
        super(context);
        this.icons = icons;
        this.invitation = invitation;
        this.glyph = glyph;
        this.primary = primary;
        setFocusable(true);
        setForeground(Ui.focusRing(context, Ui.CARD_RADIUS_DP));
        setOnClickListener(v -> tap.run());
        setOnLongClickListener(v -> { hold.run(); return true; });
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.nl_card_change)));
            }
        });
        icon = new ImageView(context) {
            @Override public void setImageDrawable(Drawable picture) {
                super.setImageDrawable(picture);
                if (app != null && picture != null) paint(tint(picture));
            }
        };
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(icon, new LayoutParams(0, 0));
        Ui.iconFeedback(icon);
        name = Ui.text(context, "", 22, true, R.color.nl_text);
        name.setMaxLines(2);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(name, new LayoutParams(-2, -2));
        paint(0);
    }

    void bind(AppEntry next, boolean projectedPhone) {
        if (bound && phone == projectedPhone && (next == null ? app == null : app != null && next.key.equals(app.key) && next.label.equals(app.label))) return;
        bound = true;
        phone = projectedPhone;
        app = next;
        paint(0);
        if (next == null) {
            icon.setTag(null); // Invalidate any pending icon load.
            icon.setImageResource(glyph);
            Palette colors = Ui.palette();
            int plate = phone ? Ui.mix(colors.surfaceHigh(), colors.accent(), .17f) : colors.surfaceHigh();
            icon.setBackground(Ui.rounded(plate, 0));
            icon.setImageTintList(ColorStateList.valueOf(phone ? colors.accent() : colors.textMuted()));
            name.setText(phone ? R.string.nl_phone : invitation);
        } else {
            icon.setImageTintList(null);
            icon.setBackground(null);
            icon.setPadding(0, 0, 0, 0);
            icons.into(icon, next.component);
            name.setText(next.label);
        }
        setContentDescription(name.getText());
        name.setTextColor(Ui.color(getContext(), next == null && !phone ? R.color.nl_text_muted : R.color.nl_text));
    }

    public AppEntry app() { return app; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        Context context = getContext();
        horizontal = height < Ui.dp(context, 168) && width >= Ui.dp(context, 148);
        anchored = !horizontal && width >= Ui.dp(context, 176) && height >= Ui.dp(context, 168);
        inset = Math.min(Ui.dp(context, anchored ? 26 : horizontal ? 16 : 9), Math.min(width, height) / 6);
        gap = Ui.dp(context, anchored ? 14 : 10);
        int contentWidth = Math.max(0, width - inset * 2);
        int contentHeight = Math.max(0, height - inset * 2);
        int size = Math.min(Ui.dp(context, anchored ? 88 : horizontal ? 66 : 80),
                horizontal ? Math.min(contentHeight, contentWidth / 3) : Math.min(2 * contentWidth / 3, contentHeight / 2));

        name.setTextSize(app == null && !phone ? (anchored ? 23 : 18) : anchored ? 29 : 21);
        name.setGravity(horizontal || anchored ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        float lineHeight = name.getPaint().getFontMetricsInt(null);
        name.setMaxLines(contentHeight >= lineHeight * (horizontal ? 2 : 3) ? 2 : 1);
        int labelWidth = horizontal ? Math.max(0, contentWidth - size - gap) : contentWidth;
        name.measure(MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.AT_MOST));
        if (!horizontal) size = Math.min(size, Math.max(0, contentHeight - name.getMeasuredHeight() - gap));
        icon.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
        if (app == null) {
            int inside = Math.round(size * .27f);
            icon.setPadding(inside, inside, inside, inside);
            if (icon.getBackground() instanceof GradientDrawable plate) plate.setCornerRadius(size * UniformIcon.CORNER);
        }
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left, height = bottom - top;
        int size = icon.getMeasuredWidth(), titleHeight = name.getMeasuredHeight();
        int iconX = horizontal || anchored ? inset : (width - size) / 2;
        int iconY = horizontal ? (height - size) / 2 : anchored ? inset : Math.max(inset, (height - size - gap - titleHeight) / 2);
        int titleX = horizontal ? iconX + size + gap : inset;
        int titleY = horizontal ? (height - titleHeight) / 2
                : anchored ? height - inset - titleHeight : Math.min(height - inset - titleHeight, iconY + size + gap);
        icon.layout(iconX, iconY, iconX + size, iconY + size);
        name.layout(titleX, titleY, titleX + name.getMeasuredWidth(), titleY + titleHeight);
    }

    private void paint(int tint) {
        Palette colors = Ui.palette();
        float corner = Ui.dp(getContext(), Ui.CARD_RADIUS_DP);
        int reflectedTint = primary ? colors.accent() : tint;
        Drawable surface = Ui.projectionPanel(getContext(), colors, Ui.CARD_RADIUS_DP, reflectedTint, primary);
        setBackground(new RippleDrawable(ColorStateList.valueOf(colors.accentDim()), surface, Ui.rounded(-1, corner)));
    }

    /** From a small copy of the icon. Its place on the card is not touched. */
    private static int tint(Drawable picture) {
        Bitmap small = Bitmap.createBitmap(TINT_PX, TINT_PX, Bitmap.Config.ARGB_8888);
        Rect place = picture.copyBounds();
        picture.setBounds(0, 0, TINT_PX, TINT_PX);
        try { picture.draw(new Canvas(small)); }
        catch (RuntimeException cannotBeCopied) { small.recycle(); return 0; }
        finally { picture.setBounds(place); }
        int[] pixels = new int[TINT_PX * TINT_PX];
        small.getPixels(pixels, 0, TINT_PX, 0, 0, TINT_PX, TINT_PX);
        small.recycle();
        return IconTint.of(pixels);
    }
}
