package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

import java.util.Locale;

/**
 * One app of Home: its symbol at the top, its name in large capitals at the bottom, both at the left edge.
 * An empty place shows an empty box and says, in quiet letters, what belongs there.
 */
public final class AppCard extends LinearLayout {
    /** Below this height the name stands beside the symbol instead of under it. */
    private static final int FLAT_DP = 132;
    private static final int LEAST_SP = 18, MOST_SP = 44;

    private final IconCache icons;
    private final AppIcon icon;
    private final TextView name;
    private final int invitation, glyph;
    private AppEntry app;
    private boolean bound;

    AppCard(Context context, IconCache icons, int invitation, int glyph, Runnable tap, Runnable hold) {
        super(context);
        this.icons = icons;
        this.invitation = invitation;
        this.glyph = glyph;
        setFocusable(true);
        setBackground(Ui.pressable(0));
        setForeground(Ui.focusRing(context));
        setOnClickListener(v -> tap.run());
        setOnLongClickListener(v -> { hold.run(); return true; });
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.nl_card_change)));
            }
        });
        icon = new AppIcon(context, 0);
        icon.setScaleType(ImageView.ScaleType.FIT_START);
        addView(icon, new LayoutParams(0, 0));
        Ui.iconFeedback(icon);
        name = Ui.text(context, "", 24, true, R.color.nl_text);
        addView(name, new LayoutParams(0, 0, 1));
    }

    void bind(AppEntry next) {
        if (bound && (next == null ? app == null : app != null && next.key.equals(app.key) && next.label.equals(app.label))) return;
        bound = true;
        app = next;
        boolean empty = next == null;
        if (empty) {
            icon.sign(glyph, Ui.palette().textMuted());
            icon.setBackground(Ui.box(getContext(), false));
        } else {
            icon.setBackground(null);
            icon.setPadding(0, 0, 0, 0);
            icons.into(icon, next.component);
        }
        name.setText(empty ? getContext().getString(invitation) : next.label);
        name.setAllCaps(!empty);
        name.setTypeface(Ui.font(getContext(), !empty));
        name.setTextColor(empty ? Ui.palette().textMuted() : Ui.palette().text());
        requestLayout();
    }

    public AppEntry app() { return app; }

    /** Symbol, name and margin follow the size of the place, on every screen in the same proportion. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        boolean flat = height < Ui.dp(getContext(), FLAT_DP), empty = bound && app == null;
        int margin = between(height * .1f, 14, 30);
        setOrientation(flat ? HORIZONTAL : VERTICAL);
        setGravity(flat ? Gravity.CENTER_VERTICAL : Gravity.START);
        setPadding(margin, margin, margin, margin);
        int size = Math.min(flat ? Math.round(height * .42f) : between(height * .2f, 34, 60), Math.max(0, width - 2 * margin));
        LayoutParams picture = (LayoutParams) icon.getLayoutParams(), text = (LayoutParams) name.getLayoutParams();
        picture.width = picture.height = size;
        text.width = flat ? 0 : -1;
        text.height = flat ? -2 : 0;
        text.leftMargin = flat ? margin : 0;
        text.topMargin = flat ? 0 : margin / 2;
        name.setGravity((flat ? Gravity.CENTER_VERTICAL : Gravity.BOTTOM) | Gravity.START);
        int room = width - 2 * margin - (flat ? size + margin : 0);
        float wanted = Math.max(sp(LEAST_SP), Math.min(sp(MOST_SP), height * (flat ? .3f : .14f))) * (empty ? .72f : 1f);
        // A name that is too long for the line beside the symbol takes a second one, if both are still readable.
        float twoLines = (height - 2 * margin) / 2.5f;
        boolean wraps = flat && twoLines >= sp(LEAST_SP) * .8f && width(shown(), wanted) > room;
        name.setMaxLines(flat && !wraps ? 1 : 2);
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, fit(wraps ? Math.min(wanted, twoLines) : wanted, room));
        if (empty) {
            int inside = Math.round(size * .22f);
            icon.setPadding(inside, inside, inside, inside);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /** As large as wanted, but never so large that a word breaks in the middle. */
    private float fit(float wanted, int room) {
        float widest = 0;
        for (String word : shown().split("\\s+")) widest = Math.max(widest, width(word, wanted));
        return widest <= room || widest == 0 ? wanted : Math.max(sp(LEAST_SP) * .8f, wanted * room / widest);
    }

    private String shown() {
        String text = name.getText().toString();
        return app == null ? text : text.toUpperCase(Locale.ROOT);
    }

    private float width(String text, float size) {
        Paint paint = new Paint(name.getPaint());
        paint.setTextSize(size);
        return paint.measureText(text);
    }

    private int between(float px, int leastDp, int mostDp) {
        return Math.round(Math.max(Ui.dp(getContext(), leastDp), Math.min(Ui.dp(getContext(), mostDp), px)));
    }

    private float sp(float size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, getResources().getDisplayMetrics());
    }
}
