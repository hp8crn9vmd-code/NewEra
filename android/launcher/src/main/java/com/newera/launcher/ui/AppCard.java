package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

/**
 * One app on Home, on glass that reflects the colors of its icon. On a wide card the name stands beside the icon, on any
 * other below it, and both stand in the middle. The entire card remains one touch target.
 */
public final class AppCard extends ViewGroup {
    private final IconCache icons;
    private final ProjectionGlass glass;
    private final LitIcon icon;
    private final TextView name;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private AppEntry app;
    private boolean open, moving;
    private boolean horizontal;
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

    void bind(AppEntry next) {
        if (app != null && next.key.equals(app.key) && next.label.equals(app.label)) return;
        app = next;
        icons.into(icon, next.component);
        name.setText(next.label);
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

    /**
     * @param self this card waits for its new place, and steps back
     * @param aimed another app is carried over this one
     */
    void setMoving(boolean self, boolean aimed) {
        if (moving != self) {
            moving = self;
            animate().cancel();
            float size = self ? .92f : 1f;
            if (Ui.motionReduced() || !isShown()) { setScaleX(size); setScaleY(size); }
            else animate().scaleX(size).scaleY(size).setDuration(140);
        }
        setForeground(self || aimed ? Ui.markRing(getContext(), Ui.CARD_RADIUS_DP) : Ui.focusRing(getContext(), Ui.CARD_RADIUS_DP));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        Context context = getContext();
        horizontal = height < Ui.dp(context, 210) && width >= Ui.dp(context, height < Ui.dp(context, 112) ? 110 : 220);
        // On a very small screen the letters give way, and not the icon: it is what the driver knows the app by.
        boolean tiny = horizontal && width < Ui.dp(context, 200);
        // A large upright card has room for a large icon and a large name.
        boolean large = !horizontal && width >= Ui.dp(context, 176) && height >= Ui.dp(context, 210);
        inset = Math.min(Ui.dp(context, large ? 20 : horizontal ? 24 : 9), Math.min(width, height) / 6);
        gap = Ui.dp(context, tiny ? 8 : large || horizontal ? 18 : 10);
        int contentWidth = Math.max(0, width - inset * 2);
        int contentHeight = Math.max(0, height - inset * 2);
        int size = Ui.dp(context, large ? 128 : horizontal ? 100 : 84);
        size = Math.min(size, horizontal ? Math.min(contentHeight, Math.round(contentWidth * .36f))
                : Math.min((large ? 3 : 2) * contentWidth / (large ? 4 : 3), contentHeight / 2));

        // A long name gets smaller letters before the icon does.
        float letters = tiny ? 17 : horizontal && height >= Ui.dp(context, 130) || large ? 27 : 21;
        int besideIcon = horizontal ? Math.max(0, contentWidth - size - gap) : contentWidth;
        name.setTextSize(letters);
        while (letters > (tiny ? 15 : 21) && longestWord() > besideIcon) name.setTextSize(letters -= 2);
        name.setGravity(horizontal ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        float lineHeight = name.getPaint().getFontMetricsInt(null);
        name.setMaxLines(contentHeight >= lineHeight * (horizontal ? 2 : 3) ? 2 : 1);
        name.measure(MeasureSpec.makeMeasureSpec(besideIcon, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(contentHeight, MeasureSpec.AT_MOST));
        if (!horizontal) size = Math.min(size, Math.max(0, contentHeight - name.getMeasuredHeight() - gap));
        icon.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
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
        int iconX = horizontal ? inset : (width - size) / 2;
        int iconY = (height - size) / 2;
        int titleX = horizontal ? iconX + size + gap : inset;
        // The icons of a row stand on one line, also beside a name that takes two.
        if (!horizontal) iconY = Math.max(inset, Math.min(height - inset - titleHeight - gap - size,
                (height - size - gap - name.getPaint().getFontMetricsInt(null)) / 2));
        int titleY = horizontal ? (height - titleHeight) / 2 : Math.min(height - inset - titleHeight, iconY + size + gap);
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
