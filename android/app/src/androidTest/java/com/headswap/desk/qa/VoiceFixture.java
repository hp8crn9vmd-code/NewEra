package com.headswap.desk.qa;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Two pages of a foreign app that the voice probe speaks to. Records only the words of the probe. */
public abstract class VoiceFixture extends Activity {
    LinearLayout page;
    EditText box;
    EditText password;
    String done = "";

    /** A magnifier that opens a search bar, below a password field. */
    public static final class Search extends VoiceFixture {
        @Override void build() {
            password = field("login_password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "Password");
            ImageButton magnifier = button("menu_search", "Search");
            magnifier.setOnClickListener(view -> {
                view.setVisibility(View.GONE);
                box = field("search_src_text", InputType.TYPE_CLASS_TEXT, "Find a song");
                box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
                box.setOnEditorActionListener((field, action, event) -> { done = field.getText().toString(); return true; });
                box.requestFocus();
            });
        }
    }

    /** A conversation. */
    public static final class Chat extends VoiceFixture {
        @Override void build() {
            box = field("message_input", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, "Write here");
            button("send_button", "Send").setOnClickListener(view -> { done = box.getText().toString(); box.setText(""); });
        }
    }

    abstract void build();

    private boolean resumed;
    @Override public void onResume() { super.onResume(); resumed = true; }
    @Override public void onPause() { resumed = false; super.onPause(); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        build();
        setContentView(page);
        page.requestFocus();
        page.post(new Runnable() {
            @Override public void run() { record(); if (!isDestroyed()) page.postDelayed(this, 100); }
        });
    }

    EditText field(String name, int type, String hint) {
        EditText field = new EditText(this);
        field.setId(id(name)); field.setInputType(type); field.setHint(hint);
        page.addView(field, new LinearLayout.LayoutParams(-1, 80));
        return field;
    }

    ImageButton button(String name, String label) {
        ImageButton button = new ImageButton(this);
        button.setId(id(name)); button.setContentDescription(label);
        page.addView(button, new LinearLayout.LayoutParams(80, 80));
        return button;
    }

    private int id(String name) { return getResources().getIdentifier(name, "id", getPackageName()); }

    private void record() {
        // The page behind keeps quiet: both write into one file.
        if (getDisplay() == null || !resumed) return;
        String value = getClass().getSimpleName() + " box=[" + (box == null ? "" : box.getText()) + "] done=[" + done + "] password=[" +
            (password == null ? "" : password.getText()) + "] focus=" + hasWindowFocus();
        File next = new File(getFilesDir(), "voice.next");
        try (FileOutputStream out = new FileOutputStream(next)) { out.write(value.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { throw new RuntimeException(e); }
        if (!next.renameTo(new File(getFilesDir(), "voice.txt"))) throw new IllegalStateException("Not recorded");
    }
}
