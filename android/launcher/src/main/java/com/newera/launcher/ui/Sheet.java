package com.newera.launcher.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.core.Contrast;
import com.newera.launcher.core.Palette;

import java.util.ArrayList;
import java.util.List;

/**
 * Every list and question of NewEra, on the phone and in the car. NewEra draws it itself: Android's own dialogs take
 * the colors of the phone maker and of the wallpaper. On a phone it rises from the lower edge, where the thumb is. On
 * a wide screen, such as that of a car, it is a card in the middle.
 */
public final class Sheet extends Dialog implements DialogInterface {
    private static final int WIDE_DP = 600, CARD_DP = 600;

    private final Builder spec;
    private final Palette colors;
    private final boolean wide, projected;
    private final Button[] buttons = new Button[3];
    private final List<View> rows = new ArrayList<>();
    private LinearLayout panel;
    private TextView message;
    private Button headerButton;

    private Sheet(Builder spec) {
        super(spec.context, R.style.NlTheme_Sheet);
        this.spec = spec;
        Configuration screen = spec.context.getResources().getConfiguration();
        wide = screen.screenWidthDp >= WIDE_DP || screen.orientation == Configuration.ORIENTATION_LANDSCAPE;
        projected = !onPhone(spec.context);
        colors = projected ? Ui.palette().forProjection() : Palette.DARK;
        setCancelable(spec.cancelable);
        setCanceledOnTouchOutside(false); // The window is as large as the screen; the ground below answers.
        if (spec.canceled != null) setOnCancelListener(spec.canceled);
        if (spec.dismissed != null) setOnDismissListener(spec.dismissed);
        build();
    }

    /** Context.getDisplay throws for a context without a display of its own; this one answers for every context. */
    @SuppressWarnings("deprecation")
    private static boolean onPhone(Context context) {
        Display display = context.getSystemService(WindowManager.class).getDefaultDisplay();
        return display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY;
    }

    /** The button, or null where the sheet has none. */
    public Button getButton(int which) { return which < 0 && which >= -3 ? buttons[-which - 1] : null; }

    /** What the head of the sheet offers beside the cross, or null. */
    public Button getHeaderButton() { return headerButton; }

    /** The lines to choose from. */
    public List<View> rows() { return rows; }

    public void setMessage(CharSequence value) {
        message.setText(value);
        message.setVisibility(value == null || value.length() == 0 ? View.GONE : View.VISIBLE);
    }

    @Override protected void onStart() {
        super.onStart();
        // With a knob or a keyboard the first turn starts at the present choice.
        if (!rows.isEmpty() && !rows.get(0).isInTouchMode()) rows.get(Math.max(0, spec.selected)).requestFocus();
    }

    private int dp(float value) { return Ui.dp(getContext(), value); }

    private TextView text(LinearLayout parent, CharSequence value, float sp, boolean strong, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Ui.font(getContext(), strong));
        view.setLineSpacing(dp(2), 1f);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private void build() {
        Context context = getContext();
        FrameLayout ground = new FrameLayout(context);
        ground.setOnClickListener(view -> { if (spec.cancelable) cancel(); });
        ground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ground.setFocusable(false);

        panel = new LinearLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                int cap = dp(spec.width), given = MeasureSpec.getSize(width);
                super.onMeasure(wide && given > cap ? MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY) : width, height);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true); // A tap beside a button must not close the sheet.
        panel.setFocusable(false);
        if (projected) {
            panel.setBackground(Ui.projectionPanel(context, colors, 28));
        } else {
            GradientDrawable paper = new GradientDrawable();
            paper.setColor(colors.surface());
            float r = dp(28), low = wide ? r : 0;
            paper.setCornerRadii(new float[]{r, r, r, r, low, low, low, low});
            panel.setBackground(paper);
        }
        panel.setClipToOutline(true);
        panel.setPadding(0, dp(wide ? 20 : 10), 0, dp(20));
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, -2, wide ? Gravity.CENTER : Gravity.BOTTOM);
        ground.addView(panel, place);

        if (!wide) {
            View handle = new View(context);
            handle.setBackground(Ui.rounded(colors.outline(), dp(2)));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(36), dp(4));
            size.gravity = Gravity.CENTER_HORIZONTAL;
            size.bottomMargin = dp(8);
            panel.addView(handle, size);
        }
        boolean list = spec.positive == null && (spec.content != null || !spec.items.isEmpty());
        header(list);

        message = text(panel, spec.message, wide ? 17 : 15, false, colors.textMuted());
        message.setPadding(dp(24), dp(2), dp(24), dp(4));
        setMessage(spec.message);

        View body = spec.content != null ? spec.content : items();
        if (body != null) {
            if (body.getParent() instanceof ViewGroup old) old.removeView(body);
            if (!(body instanceof AbsListView) && !(body instanceof ScrollView) && spec.scroll) {
                body = scrolling(body);
            }
            // Gives way when the sheet is higher than the screen, or the keyboard needs the room.
            panel.addView(body, new LinearLayout.LayoutParams(-1, -2, 1f));
        } else {
            // A long text on a small phone with large letters scrolls. It must not push the buttons off the screen.
            panel.removeView(message);
            ScrollView scroll = scrolling(message);
            scroll.setFocusable(false); // The knob of the car goes to the buttons.
            panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1f));
        }
        buttons(list);

        Window window = getWindow();
        window.setDecorFitsSystemWindows(false);
        window.setLayout(-1, -1);
        if (Ui.motionReduced()) window.setWindowAnimations(0);
        ground.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            int gap = wide ? dp(16) : 0;
            // On a phone the sheet itself reaches the lower edge, below the bar of the system.
            boolean keyboard = insets.isVisible(WindowInsets.Type.ime());
            view.setPadding(safe.left + gap, safe.top + dp(16), safe.right + gap, wide || keyboard ? safe.bottom + gap : 0);
            panel.setPadding(0, panel.getPaddingTop(), 0, dp(20) + (wide || keyboard ? 0 : safe.bottom));
            return insets;
        });
        setContentView(ground);
    }

    private ScrollView scrolling(View body) {
        ScrollView scroll = new ScrollView(getContext());
        scroll.setDefaultFocusHighlightEnabled(false); // Android would shade the whole text after a key press.
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(16));
        scroll.addView(body);
        return scroll;
    }

    private void header(boolean close) {
        if (spec.title == null && !close) return;
        LinearLayout head = new LinearLayout(getContext());
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(24), 0, dp(close ? 12 : 24), dp(4));
        head.setMinimumHeight(dp(48));
        panel.addView(head, new LinearLayout.LayoutParams(-1, -2));
        TextView title = text(head, spec.title, wide ? 23 : 21, true, colors.text());
        title.setMaxLines(3);
        title.setAccessibilityHeading(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        if (spec.header != null) {
            // Beside a button one long word would be torn apart. It becomes smaller instead.
            title.setMaxLines(1);
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.getLayoutParams().height = dp(48);
            title.setAutoSizeTextTypeUniformWithConfiguration(dp(12), Math.max(dp(13), Math.round(title.getTextSize())), 1, TypedValue.COMPLEX_UNIT_PX);
        }
        if (!close) return;
        if (spec.header != null) {
            headerButton = new Button(getContext());
            headerButton.setText(spec.header);
            headerButton.setAllCaps(false);
            headerButton.setSingleLine();
            headerButton.setTextSize(16);
            headerButton.setTypeface(Ui.font(getContext(), true));
            headerButton.setTextColor(colors.text());
            headerButton.setMinHeight(0);
            headerButton.setMinimumHeight(0);
            headerButton.setMinWidth(0);
            headerButton.setMinimumWidth(0);
            headerButton.setStateListAnimator(null);
            headerButton.setBackground(projected ? Ui.projectionButton(getContext(), colors, 24) : focusable(colors.surfaceHigh(), 24));
            headerButton.setForeground(focus(24));
            headerButton.setPadding(dp(20), 0, dp(20), 0);
            headerButton.setOnClickListener(view -> spec.headerClick.run());
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(48));
            size.setMarginEnd(dp(8));
            head.addView(headerButton, size);
        }
        ImageButton cross = new ImageButton(getContext());
        CharSequence label = spec.negative == null ? getContext().getText(R.string.nl_action_cancel) : spec.negative;
        cross.setImageResource(R.drawable.nl_close);
        cross.setImageTintList(ColorStateList.valueOf(colors.textMuted()));
        cross.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cross.setContentDescription(label);
        cross.setTooltipText(label);
        cross.setPadding(dp(13), dp(13), dp(13), dp(13));
        cross.setBackground(focusable(0, 24));
        cross.setOnClickListener(view -> {
            if (spec.negativeClick != null) { spec.negativeClick.onClick(this, BUTTON_NEGATIVE); dismiss(); }
            else cancel();
        });
        head.addView(cross, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    /** The lines to choose from, each a card of its own. The present choice has an outline and a filled mark. */
    private View items() {
        if (spec.items.isEmpty()) return null;
        Context context = getContext();
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), 0);
        boolean single = spec.selected != Builder.PLAIN;
        for (int i = 0; i < spec.items.size(); i++) {
            Item item = spec.items.get(i);
            int index = i;
            boolean on = i == spec.selected;
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(wide ? 72 : 64));
            row.setPaddingRelative(dp(16), dp(10), dp(16), dp(10));
            paint(row, on);
            if (item.picture != null) {
                ImageView art = new ImageView(context);
                art.setImageDrawable(item.picture);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(item.pictureWidth), dp(item.pictureHeight));
                size.setMarginEnd(dp(16));
                row.addView(art, size);
            }
            LinearLayout copy = new LinearLayout(context);
            copy.setOrientation(LinearLayout.VERTICAL);
            text(copy, item.title, wide ? 19 : 16, false, colors.text());
            if (!item.detail.isEmpty()) text(copy, item.detail, wide ? 15 : 14, false, colors.textMuted()).setPadding(0, dp(1), 0, 0);
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
            if (single) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(24), dp(24));
                size.setMarginStart(dp(14));
                row.addView(mark(on), size);
            }
            row.setContentDescription(item.detail.isEmpty() ? item.title : item.title + ". " + item.detail);
            row.setSelected(on);
            Ui.asButton(row, null);
            row.setOnClickListener(view -> {
                if (spec.keepOpen) choose(index); else dismiss();
                spec.itemClick.onClick(this, index);
            });
            rows.add(row);
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
            line.topMargin = dp(8);
            list.addView(row, line);
        }
        return list;
    }

    private ImageView mark(boolean on) {
        ImageView mark = new ImageView(getContext());
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        paintMark(mark, on);
        return mark;
    }

    private void paintMark(ImageView mark, boolean on) {
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        if (on) disc.setColor(colors.accent()); else disc.setStroke(dp(2), colors.outline());
        mark.setBackground(disc);
        mark.setPadding(dp(4), dp(4), dp(4), dp(4));
        mark.setImageDrawable(on ? getContext().getDrawable(R.drawable.nl_check) : null);
        mark.setImageTintList(ColorStateList.valueOf(colors.onAccent()));
    }

    private void paint(View row, boolean on) {
        Drawable card;
        if (projected && !on) {
            card = Ui.projectionPanel(getContext(), colors, 20);
        } else {
            GradientDrawable plain = Ui.rounded(colors.surfaceHigh(), dp(20));
            if (on) plain.setStroke(dp(2), colors.accent());
            card = plain;
        }
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(colors.accentDim()), card, Ui.rounded(-1, dp(20))));
        row.setForeground(focus(20));
    }

    private void choose(int chosen) {
        for (int i = 0; i < rows.size(); i++) {
            LinearLayout row = (LinearLayout) rows.get(i);
            paint(row, i == chosen);
            row.setSelected(i == chosen);
            if (row.getChildAt(row.getChildCount() - 1) instanceof ImageView mark) paintMark(mark, i == chosen);
        }
    }

    /** What the knob of the car or a keyboard chose. */
    private Drawable focus(float radiusDp) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        GradientDrawable ring = Ui.rounded(0, dp(radiusDp));
        ring.setStroke(dp(3), colors.accent());
        states.addState(new int[]{android.R.attr.state_focused}, ring);
        states.addState(new int[]{}, Ui.rounded(0, 0));
        return states;
    }

    private Drawable focusable(int fill, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(colors.accentDim()), fill == 0 ? null : Ui.rounded(fill, dp(radiusDp)), Ui.rounded(-1, dp(radiusDp)));
    }

    private void buttons(boolean list) {
        boolean cancel = spec.negative != null && !list;
        if (spec.positive == null && spec.neutral == null && !cancel) return;
        LinearLayout stack = new LinearLayout(getContext());
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setPadding(dp(24), dp(16), dp(24), 0);
        panel.addView(stack, new LinearLayout.LayoutParams(-1, -2));

        // In the car the height is scarce: the lines between the title and the buttons need it.
        if (wide && spec.positive != null && spec.neutral != null && !cancel) {
            LinearLayout main = new LinearLayout(getContext());
            main.setBaselineAligned(false);
            stack.addView(main, new LinearLayout.LayoutParams(-1, -2));
            button(main, BUTTON_NEUTRAL, spec.neutral, spec.neutralClick, true, false);
            button(main, BUTTON_POSITIVE, spec.positive, spec.positiveClick, true, true);
            return;
        }
        boolean both = spec.positive != null && cancel;
        // Two long names do not fit beside each other on a phone.
        boolean beside = both && (wide || Math.max(spec.positive.length(), spec.negative.length()) <= 14
                && getContext().getResources().getConfiguration().fontScale <= 1.3f && fitsBeside(spec.positive) && fitsBeside(spec.negative));
        LinearLayout main = new LinearLayout(getContext());
        main.setBaselineAligned(false);
        main.setOrientation(beside ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        stack.addView(main, new LinearLayout.LayoutParams(-1, -2));
        if (beside) {
            button(main, BUTTON_NEGATIVE, spec.negative, spec.negativeClick, true, false);
            button(main, BUTTON_POSITIVE, spec.positive, spec.positiveClick, true, true);
        } else {
            if (spec.positive != null) button(main, BUTTON_POSITIVE, spec.positive, spec.positiveClick, false, true);
            if (cancel) button(main, BUTTON_NEGATIVE, spec.negative, spec.negativeClick, false, false);
        }
        if (spec.neutral != null) button(stack, BUTTON_NEUTRAL, spec.neutral, spec.neutralClick, false, false);
    }

    /** Whether the name of a button stays on one line in half the width of a phone. */
    private boolean fitsBeside(CharSequence label) {
        TextPaint paint = new TextPaint();
        paint.setTypeface(Ui.font(getContext(), true));
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16, getContext().getResources().getDisplayMetrics()));
        int half = (dp(getContext().getResources().getConfiguration().screenWidthDp) - dp(2 * 24 + 12)) / 2;
        return paint.measureText(label.toString()) <= half - dp(2 * 16);
    }

    private void button(LinearLayout parent, int which, CharSequence label, OnClickListener click, boolean beside, boolean main) {
        Button button = new Button(getContext());
        int fill = main ? spec.destructive ? Palette.DANGER_FILL : colors.accent() : which == BUTTON_NEUTRAL ? 0 : colors.surfaceHigh();
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(wide ? 18 : 16);
        button.setTypeface(Ui.font(getContext(), true));
        button.setTextColor(!main ? which == BUTTON_NEUTRAL ? colors.accent() : colors.text()
                : Contrast.ratio(colors.onAccent(), fill) >= Contrast.ratio(-1, fill) ? colors.onAccent() : -1);
        button.setMinHeight(dp(wide ? 60 : 52));
        button.setMinimumHeight(dp(wide ? 60 : 52));
        button.setStateListAnimator(null);
        button.setBackground(focusable(fill, 18));
        button.setForeground(focus(18));
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        button.setOnClickListener(view -> { if (click != null) click.onClick(this, which); dismiss(); });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(beside ? 0 : -1, -2, beside ? 1f : 0f);
        if (beside && parent.getChildCount() > 0) size.setMarginStart(dp(12));
        size.topMargin = beside ? 0 : dp(parent.getChildCount() > 0 || which == BUTTON_NEUTRAL ? 8 : 0);
        parent.addView(button, size);
        buttons[-which - 1] = button;
    }

    /** One line of a list: what it is, what it means, and a picture where one helps. */
    public static final class Item {
        final String title, detail;
        Drawable picture;
        int pictureWidth, pictureHeight;

        public Item(String title, String detail) { this.title = title; this.detail = detail == null ? "" : detail; }

        public Item picture(Drawable value, int widthDp, int heightDp) {
            picture = value;
            pictureWidth = widthDp;
            pictureHeight = heightDp;
            return this;
        }
    }

    /** Named after Android's own builder, so that a question reads the same in the code. */
    public static final class Builder {
        private static final int PLAIN = -2;
        final Context context;
        final List<Item> items = new ArrayList<>();
        CharSequence title, message, positive, negative, neutral;
        OnClickListener positiveClick, negativeClick, neutralClick, itemClick;
        OnCancelListener canceled;
        OnDismissListener dismissed;
        View content;
        CharSequence header;
        Runnable headerClick;
        int selected = PLAIN, width = CARD_DP;
        boolean cancelable = true, destructive, keepOpen, scroll = true;

        public Builder(Context context) { this.context = context; }

        public Builder setTitle(CharSequence value) { title = value; return this; }
        public Builder setTitle(int value) { return setTitle(context.getText(value)); }
        public Builder setMessage(CharSequence value) { message = value; return this; }
        public Builder setMessage(int value) { return setMessage(context.getText(value)); }
        public Builder setView(View value) { content = value; return this; }
        /** The content divides its height itself, such as a search field above a list. */
        public Builder setOwnScroll() { scroll = false; return this; }
        public Builder setCancelable(boolean value) { cancelable = value; return this; }
        public Builder setOnCancelListener(OnCancelListener value) { canceled = value; return this; }
        public Builder setOnDismissListener(OnDismissListener value) { dismissed = value; return this; }
        public Builder setPositiveButton(CharSequence value, OnClickListener click) { positive = value; positiveClick = click; return this; }
        public Builder setPositiveButton(int value, OnClickListener click) { return setPositiveButton(context.getText(value), click); }
        public Builder setNegativeButton(CharSequence value, OnClickListener click) { negative = value; negativeClick = click; return this; }
        public Builder setNegativeButton(int value, OnClickListener click) { return setNegativeButton(context.getText(value), click); }
        public Builder setNeutralButton(CharSequence value, OnClickListener click) { neutral = value; neutralClick = click; return this; }
        public Builder setNeutralButton(int value, OnClickListener click) { return setNeutralButton(context.getText(value), click); }
        /** What concerns everything in the sheet, in its head. The sheet stays open. */
        public Builder setHeaderButton(CharSequence value, Runnable click) { header = value; headerClick = click; return this; }
        /** At most this wide on a wide screen. A list with long lines needs more than a question. */
        public Builder setWidth(int dp) { width = dp; return this; }
        /** The main button removes something. */
        public Builder setDestructive() { destructive = true; return this; }

        /** Lines that each do something at once. */
        public Builder setItems(CharSequence[] titles, OnClickListener click) {
            List<Item> lines = new ArrayList<>();
            for (CharSequence line : titles) lines.add(new Item(line.toString(), ""));
            return setItems(lines, click);
        }
        public Builder setItems(List<Item> lines, OnClickListener click) {
            items.clear();
            items.addAll(lines);
            itemClick = click;
            return this;
        }
        /** One of several values; the present one is marked. A tap chooses it and closes the sheet. */
        public Builder setChoices(List<Item> lines, int present, OnClickListener click) {
            selected = present < 0 ? -1 : present;
            return setItems(lines, click);
        }
        /** The same, but the sheet stays open until its main button. */
        public Builder keepOpen() { keepOpen = true; return this; }

        public Sheet create() { return new Sheet(this); }
        public Sheet show() { Sheet sheet = create(); sheet.show(); return sheet; }
    }
}
