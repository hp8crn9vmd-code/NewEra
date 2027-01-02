package com.headswap.desk.qa;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewStructure;
import android.view.WindowManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Pages of a foreign app that the voice probe speaks to. Records only the words of the probe. */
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
                box.setOnEditorActionListener((field, action, event) -> { done = field.getText().toString(); searches++; return true; });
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

    /** A conversation that hides its content from assistants, as messengers and banks do. */
    public static final class Quiet extends VoiceFixture {
        @Override void build() {
            box = field("message_input", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, "Write here");
            button("send_button", "Send").setOnClickListener(view -> { done = box.getText().toString(); box.setText(""); });
        }
        @Override LinearLayout page() {
            return new LinearLayout(this) {
                @Override public void dispatchProvideStructure(ViewStructure structure) { structure.setClassName("Hidden"); }
            };
        }
    }

    /** A page that is drawn instead of built of views. Only the keyboard knows that the driver can write there. */
    public static final class Drawn extends VoiceFixture {
        private final StringBuilder words = new StringBuilder();
        private View paper;
        private boolean all;

        @Override void build() {
            paper = new View(this) {
                @Override public boolean onCheckIsTextEditor() { return true; }
                @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                    info.inputType = InputType.TYPE_CLASS_TEXT;
                    info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
                    return new BaseInputConnection(this, true);
                }
                @Override public boolean onKeyDown(int code, KeyEvent event) {
                    if (code == KeyEvent.KEYCODE_A && event.isCtrlPressed()) all = true;
                    else if (code == KeyEvent.KEYCODE_ENTER) done = words.toString();
                    else if (code == KeyEvent.KEYCODE_V && event.isCtrlPressed()) {
                        if (all) words.setLength(0);
                        all = false;
                        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
                        if (clip != null) words.append(clip.getItemAt(0).getText());
                    } else return super.onKeyDown(code, event);
                    return true;
                }
            };
            paper.setFocusable(true);
            paper.setFocusableInTouchMode(true);
            page.addView(paper, new LinearLayout.LayoutParams(-1, -1));
        }

        @Override View first() { return paper; }
        @Override CharSequence written() { return words; }
    }

    abstract void build();
    LinearLayout page() { return new LinearLayout(this); }
    /** What has the focus when the page opens. */
    View first() { return page; }
    CharSequence written() { return box == null ? "" : box.getText(); }

    /** Tells this page from the one before, which goes on recording until the new one stands in front. */
    private final long born = android.os.SystemClock.uptimeMillis();
    /** Of all pages together. */
    static int searches;
    private boolean resumed;
    @Override public void onResume() { super.onResume(); resumed = true; }
    @Override public void onPause() { resumed = false; super.onPause(); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        page = page();
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        build();
        setContentView(page);
        first().requestFocus();
        page.post(new Runnable() {
            @Override public void run() { record(); if (!isDestroyed()) page.postDelayed(this, 100); }
        });
    }

    EditText field(String name, int type, String hint) {
        EditText field = new EditText(this) {
            @Override public boolean onTextContextMenuItem(int item) {
                if (item == android.R.id.paste || item == android.R.id.pasteAsPlainText) way("menu");
                return super.onTextContextMenuItem(item);
            }
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(event.getKeyCode())) way(KeyEvent.keyCodeToString(event.getKeyCode()).substring(8) + event.getRepeatCount());
                return super.dispatchKeyEvent(event);
            }
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                way("connects");
                InputConnection target = super.onCreateInputConnection(info);
                return target == null ? null : new android.view.inputmethod.InputConnectionWrapper(target, true) {
                    @Override public boolean commitText(CharSequence text, int cursor) { way("keyboard writes " + text.length()); return super.commitText(text, cursor); }
                    @Override public boolean performContextMenuAction(int item) { way("keyboard menu"); return super.performContextMenuAction(item); }
                    @Override public boolean sendKeyEvent(KeyEvent event) { way("keyboard key " + event.getKeyCode()); return super.sendKeyEvent(event); }
                };
            }
        };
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

    /** How the words came, in case they came twice. */
    private final StringBuilder way = new StringBuilder();
    final void way(String step) { if (way.length() < 900) way.append(android.os.SystemClock.uptimeMillis() % 100000).append(' ').append(step).append(", "); }

    private int id(String name) { return getResources().getIdentifier(name, "id", getPackageName()); }

    private void record() {
        // The page behind keeps quiet: both write into one file.
        if (getDisplay() == null || !resumed) return;
        String value = getClass().getSimpleName() + " box=[" + written() + "] done=[" + done + "] password=[" +
            (password == null ? "" : password.getText()) + "] focus=" + hasWindowFocus() + " born=" + born + " searches=" + searches + " way=" + way;
        File next = new File(getFilesDir(), "voice.next");
        try (FileOutputStream out = new FileOutputStream(next)) { out.write(value.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { throw new RuntimeException(e); }
        if (!next.renameTo(new File(getFilesDir(), "voice.txt"))) throw new IllegalStateException("Not recorded");
    }
}
