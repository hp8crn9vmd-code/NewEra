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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.IconTint;
import com.newera.launcher.core.Palette;

/**
 * One app on Home: a large icon, its name, and a surface in the color of the icon, so that the card is
 * found by color before it is read. A tap opens the app, holding the card changes it.
 */
public final class AppCard extends LinearLayout {
    private static final int TINT_PX = 24;
    /** Lower cards put the name beside the icon. */
    private static final int FLAT_DP = 132;

    private final IconCache icons;
    private final int invitation, glyph;
    private final ImageView icon;
    private final TextView name;
    private AppEntry app;
    private boolean bound;

    /** @param invitation what an empty card offers, with its {@code glyph} */
    AppCard(Context context, IconCache icons, int invitation, int glyph, Runnable tap, Runnable hold) {
        super(context);
        this.icons = icons;
        this.invitation = invitation;
        this.glyph = glyph;
        setGravity(Gravity.CENTER);
        setFocusable(true);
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
        addView(name, new LayoutParams(-2, -2));
        paint(0);
    }

    void bind(AppEntry next) {
        if (bound && (next == null ? app == null : app != null && next.key.equals(app.key) && next.label.equals(app.label))) return;
        bound = true;
        app = next;
        paint(0);
        if (next == null) {
            icon.setTag(null); // Invalidate any pending icon load.
            icon.setImageResource(glyph);
            icon.setImageTintList(ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
            name.setText(invitation);
        } else {
            icon.setImageTintList(null);
            icons.into(icon, next.component);
            name.setText(next.label);
        }
        name.setTextColor(Ui.color(getContext(), next == null ? R.color.nl_text_muted : R.color.nl_text));
    }

    public AppEntry app() { return app; }

    /** Icon and name follow the size of the card, on every screen in the same proportion. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        boolean flat = height < Ui.dp(getContext(), FLAT_DP);
        int side = Ui.dp(getContext(), 16), gap = Ui.dp(getContext(), flat ? 14 : Math.min(18, Math.max(8, px(height) / 16)));
        int size = Math.min(Ui.dp(getContext(), 120), Math.round(flat ? height * .5f : Math.min(height * .42f, width * .4f)));
        if (app == null) size = Math.round(size * .5f);
        setOrientation(flat ? HORIZONTAL : VERTICAL);
        setPadding(side, 0, side, 0);
        icon.getLayoutParams().width = icon.getLayoutParams().height = size;
        LayoutParams text = (LayoutParams) name.getLayoutParams();
        text.leftMargin = flat ? gap : 0;
        text.topMargin = flat ? 0 : gap;
        name.setGravity(flat ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        name.setTextSize(app == null ? 18 : flat || height < Ui.dp(getContext(), 200) ? 19 : 23);
        super.onMeasure(widthSpec, heightSpec);
    }

    private int px(int height) { return Math.round(height / getResources().getDisplayMetrics().density); }

    private void paint(int tint) {
        Palette colors = Ui.palette();
        int[] glass = colors.glass();
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                IconTint.over(glass[0], tint, .85f, colors.text()), IconTint.over(glass[1], tint, .6f, colors.text()),
                IconTint.over(glass[2], tint, .35f, colors.text())});
        float corner = Ui.dp(getContext(), Ui.CARD_RADIUS_DP);
        surface.setCornerRadius(corner);
        int line = Math.max(1, Ui.dp(getContext(), 1));
        // An empty card is a place, not an app: only its outline is drawn.
        if (bound && app == null) {
            surface.setColors(new int[]{0, 0});
            surface.setStroke(Math.max(2, Ui.dp(getContext(), 1.5f)), colors.glassStroke(), Ui.dp(getContext(), 8), Ui.dp(getContext(), 7));
        } else surface.setStroke(line, IconTint.over(colors.glassStroke(), tint, .6f, colors.text()));
        setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_accent_dim)), surface,
                Ui.rounded(0xffffffff, corner)));
    }

    /** From a small copy of the icon. Its place on the card is not touched. */
    private static int tint(Drawable picture) {
        Bitmap small = Bitmap.createBitmap(TINT_PX, TINT_PX, Bitmap.Config.ARGB_8888);
        Rect place = picture.copyBounds();
        picture.setBounds(0, 0, TINT_PX, TINT_PX);
        try { picture.draw(new Canvas(small)); }
        catch (RuntimeException cannotBeCopied) { return 0; }
        finally { picture.setBounds(place); }
        int[] pixels = new int[TINT_PX * TINT_PX];
        small.getPixels(pixels, 0, TINT_PX, 0, 0, TINT_PX, TINT_PX);
        small.recycle();
        return IconTint.of(pixels);
    }
}
