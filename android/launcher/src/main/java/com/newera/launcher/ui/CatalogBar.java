package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.core.Palette;

import java.util.function.Consumer;

/** Replaces the catalog title with its inline search. The keyboard appears only on request. */
public final class CatalogBar extends LinearLayout {
    private final LinearLayout heading, search;
    private final ImageButton start, clear;
    private final EditText editor;
    private final Runnable restoreFocus;
    private Runnable searchChanged = () -> {};

    public CatalogBar(Context context, Palette colors, boolean searchAction, Runnable restoreFocus,
                      Consumer<String> queryChanged) {
        super(context);
        this.restoreFocus = restoreFocus;
        setOrientation(VERTICAL);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMinimumHeight(Ui.dp(context, 56));
        TextView title = Ui.text(context, context.getString(R.string.nl_dock_apps), 25, true, R.color.nl_text);
        title.setTextColor(colors.text());
        title.setAccessibilityHeading(true);
        title.setMaxLines(1);
        heading.addView(title, new LayoutParams(0, -2, 1f));
        start = iconButton(R.drawable.nl_search, R.string.nl_apps_search, colors);
        start.setOnClickListener(view -> openSearch());
        if (searchAction) heading.addView(start, new LayoutParams(Ui.dp(context, 68), Ui.dp(context, 56)));
        addView(heading, new LayoutParams(-1, -2));

        search = new LinearLayout(context);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setBackground(Ui.projectionPanel(context, colors, 16));
        search.setMinimumHeight(Ui.dp(context, 56));
        search.setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 2), 0);
        ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.nl_search);
        icon.setImageTintList(ColorStateList.valueOf(colors.accent()));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        search.addView(icon, new LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)));

        editor = new EditText(context);
        editor.setHint(R.string.nl_apps_search_hint);
        editor.setHintTextColor(colors.textMuted());
        editor.setTextColor(colors.text());
        editor.setTextSize(19);
        editor.setTypeface(Ui.font(context, false));
        editor.setSingleLine(true);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setShowSoftInputOnFocus(false);
        editor.setBackground(null);
        editor.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), 0, Ui.dp(context, 8));
        editor.setMinimumHeight(Ui.dp(context, 52));
        editor.setOnClickListener(view -> typeSearch());
        editor.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            dismissInput();
            return true;
        });
        search.addView(editor, new LayoutParams(0, -2, 1f));

        clear = iconButton(R.drawable.nl_close, R.string.nl_apps_search_close, colors);
        clear.setOnClickListener(view -> {
            if (editor.length() == 0) closeSearch();
            else editor.getText().clear();
        });
        search.addView(clear, new LayoutParams(Ui.dp(context, 62), Ui.dp(context, 54)));
        addView(search, new LayoutParams(-1, -2));
        search.setVisibility(GONE);
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                String label = context.getString(text.length() == 0 ? R.string.nl_apps_search_close : R.string.nl_apps_search_clear);
                clear.setContentDescription(label);
                clear.setTooltipText(label);
                queryChanged.accept(text.toString());
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private ImageButton iconButton(int icon, int label, Palette colors) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setImageTintList(ColorStateList.valueOf(colors.text()));
        button.setBackground(Ui.projectionButton(getContext(), colors, 14));
        button.setForeground(Ui.focusRing(getContext(), 14, colors));
        return button;
    }

    public void onSearchChanged(Runnable listener) { searchChanged = listener; }

    public boolean isSearching() { return search.getVisibility() == VISIBLE; }
    public boolean isEditing() { return editor.hasFocus(); }
    public String query() { return editor.getText().toString(); }
    public View searchAction() { return isSearching() ? clear : start; }

    public void toggleSearch() {
        if (!closeSearch()) openSearch();
    }

    private void openSearch() {
        heading.setVisibility(GONE);
        search.setVisibility(VISIBLE);
        typeSearch();
        searchChanged.run();
    }

    public boolean closeSearch() {
        if (!isSearching()) return false;
        dismissInput();
        search.setVisibility(GONE);
        heading.setVisibility(VISIBLE);
        if (editor.length() > 0) editor.getText().clear();
        searchChanged.run();
        return true;
    }

    public void dismissInput() {
        if (!editor.hasFocus()) return;
        InputMethodManager ime = getContext().getSystemService(InputMethodManager.class);
        if (ime != null && editor.getWindowToken() != null) ime.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        restoreFocus.run();
        editor.clearFocus();
    }

    private void typeSearch() {
        editor.requestFocus();
        InputMethodManager ime = getContext().getSystemService(InputMethodManager.class);
        if (ime != null) ime.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
    }
}
