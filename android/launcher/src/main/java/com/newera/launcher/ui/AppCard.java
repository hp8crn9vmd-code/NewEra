package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.apps.UniformIcon;
import com.newera.launcher.core.Palette;

/**
 * One app on Home, on glass that reflects the colors of its icon. On a wide screen the name stands beside the icon, on
 * an upright one below it, and on a narrow card both stand in the middle. The entire card remains one touch target.
 */
public final class AppCard extends ViewGroup {
    private final IconCache icons;
    private final ProjectionGlass glass;
    private final LitIcon icon;
    private final TextView name;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private AppEntry app;
    private boolean bound, phone, open;
    private boolean horizontal, anchored;
    private int inset, gap;

    AppCard(Context context, IconCache icons, Runnable tap, Runnable hold) {
        super(context);
        this.icons = icons;
        glass = Ui.projectionPanel(context, Ui.palette(), Ui.CARD_RADIUS_DP, 0);
        setBackground(Ui.pressableGlass(context, Ui.palette(), glass, Ui.CARD_RADIUS_DP));
        setFocusable(true);
        setForeground(Ui.focusRing(context, Ui.CARD_RADIUS_DP));
        setOnClickListener(v -> tap.run());
        setOnLongClickListener(v -> { hold.run(); return true; });
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.nl_card_options)));
            }
        });
        icon = new LitIcon(context, glass);
        addView(icon, new LayoutParams(0, 0));
        Ui.iconFeedback(icon);
        name = Ui.text(context, "", 22, true, R.color.nl_text);
        name.setMaxLines(2);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(name, new LayoutParams(-2, -2));
        mark.setColor(Ui.palette().accent());
    }

    boolean isPhone() { return bound && phone; }

    /** @param projectedPhone the calls of NewEra itself, which have no app icon */
    void bind(AppEntry next, boolean projectedPhone) {
        if (bound && phone == projectedPhone && (next == null ? app == null : app != null && next.key.equals(app.key) && next.label.equals(app.label))) return;
        bound = true;
        phone = projectedPhone;
        app = next;
        if (next == null) {
            icon.setTag(null); // Invalidate any pending icon load.
            Palette colors = Ui.palette();
            icon.light(colors.accent());
            icon.setImageResource(R.drawable.nl_phone);
            icon.setBackground(Ui.rounded(Ui.mix(colors.surfaceHigh(), colors.accent(), .17f), 0));
            icon.setImageTintList(ColorStateList.valueOf(colors.accent()));
            name.setText(R.string.nl_phone);
        } else {
            icon.setImageTintList(null);
            icon.setBackground(null);
            icon.setPadding(0, 0, 0, 0);
            icon.lightFromPicture();
            icons.into(icon, next.component);
            name.setText(next.label);
        }
        setContentDescription(name.getText());
        requestLayout();
    }

    public AppEntry app() { return app; }

    void setOpen(boolean value) {
        if (open == value) return;
        open = value;
        setStateDescription(value ? getContext().getString(R.string.nl_card_open) : null);
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        Context context = getContext();
        horizontal = height < Ui.dp(context, 112) ? width >= Ui.dp(context, 148) : height < Ui.dp(context, 210) && width >= Ui.dp(context, 250);
        anchored = !horizontal && width >= Ui.dp(context, 176) && height >= Ui.dp(context, 210);
        inset = Math.min(Ui.dp(context, anchored ? 24 : horizontal ? 24 : 9), Math.min(width, height) / 6);
        gap = Ui.dp(context, anchored ? 14 : horizontal ? 18 : 10);
        int contentWidth = Math.max(0, width - inset * 2);
        int contentHeight = Math.max(0, height - inset * 2);
        int size = Ui.dp(context, anchored ? 104 : horizontal ? 100 : 84);
        size = Math.min(size, horizontal ? Math.min(contentHeight, Math.round(contentWidth * .36f))
                : anchored ? Math.min(contentWidth, contentHeight / 2) : Math.min(2 * contentWidth / 3, contentHeight / 2));

        // A long name gets smaller letters before the icon does.
        float letters = horizontal && height >= Ui.dp(context, 130) || anchored ? 27 : 21;
        int besideIcon = horizontal ? Math.max(0, contentWidth - size - gap) : contentWidth;
        name.setTextSize(letters);
        while (letters > 21 && longestWord() > besideIcon) name.setTextSize(letters -= 2);
        name.setGravity(horizontal || anchored ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        float lineHeight = name.getPaint().getFontMetricsInt(null);
        name.setMaxLines(contentHeight >= lineHeight * (horizontal ? 2 : 3) ? 2 : 1);
        name.measure(MeasureSpec.makeMeasureSpec(besideIcon, MeasureSpec.EXACTLY),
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

    /** A name may take two lines, but no word is broken. */
    private float longestWord() {
        float longest = 0;
        for (String word : name.getText().toString().split("\\s+")) longest = Math.max(longest, name.getPaint().measureText(word));
        return longest;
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
        if (width > 0 && height > 0) glass.setLight((iconX + size / 2f) / width, (iconY + size / 2f) / height);
    }

    /** A small light in the corner tells that the app runs. */
    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!open) return;
        float radius = Ui.dp(getContext(), 4), away = Math.max(Ui.dp(getContext(), 16), inset * .8f);
        canvas.drawCircle(getWidth() - away, away, radius, mark);
    }
}
