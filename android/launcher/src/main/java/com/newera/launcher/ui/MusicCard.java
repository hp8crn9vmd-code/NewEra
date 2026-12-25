package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.headswap.desk.component.api.ProfileContract;
import com.headswap.desk.component.api.ProfileNowPlaying;
import com.newera.launcher.R;

import java.util.function.IntConsumer;

/**
 * What the phone plays, from the snapshot of the host. Lies in a row on the Home page, and stands as
 * the column beside an open app, which is exactly the area that the host reserves for it.
 */
public final class MusicCard extends LinearLayout {
    private static final int PLAY_DP = 68, SKIP_DP = 64, GLYPH_DP = 30, PAD_DP = 20, BESIDE_DP = 620;

    private final boolean column;
    private final ImageView cover;
    private final LinearLayout texts, controls;
    private final TextView title, detail;
    private final ImageButton playPause;
    private boolean controlsBeside;

    public MusicCard(Context context, boolean column, IntConsumer command) {
        super(context);
        this.column = column;
        setOrientation(column ? VERTICAL : HORIZONTAL);
        setGravity(column ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
        setBackground(column ? Ui.dockGlass(context, true) : Ui.glass(context, Ui.CARD_RADIUS_DP));
        int pad = Ui.dp(context, PAD_DP);
        setPadding(pad, pad, pad, pad);

        cover = new ImageView(context);
        cover.setBackground(Ui.rounded(Ui.color(context, R.color.nl_surface_high), 0));
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(context, 14));
            }
        });
        cover.setClipToOutline(true);
        cover.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Ui.visible(cover, false);
        addView(cover, new LayoutParams(0, 0));

        texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        title = Ui.text(context, "", column ? 21 : 25, true, R.color.nl_text);
        texts.addView(title, new LayoutParams(-1, -2));
        detail = Ui.text(context, "", 16, false, R.color.nl_text_muted);
        detail.setMaxLines(2);
        if (column) { title.setGravity(Gravity.CENTER_HORIZONTAL); detail.setGravity(Gravity.CENTER_HORIZONTAL); }
        detail.setPadding(0, Ui.dp(context, 6), 0, 0);
        texts.addView(detail, new LayoutParams(-1, -2));

        controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER_VERTICAL | (column ? Gravity.CENTER_HORIZONTAL : Gravity.LEFT));
        ImageButton previous = button(R.drawable.nl_previous, R.string.nl_music_previous, SKIP_DP);
        playPause = button(R.drawable.nl_play, R.string.nl_music_play_pause, PLAY_DP);
        playPause.setBackground(Ui.pressable(context, Ui.color(context, R.color.nl_accent), Ui.dp(context, PLAY_DP / 2f)));
        playPause.setImageTintList(ColorStateList.valueOf(Ui.color(context, R.color.nl_bg)));
        ImageButton next = button(R.drawable.nl_next, R.string.nl_music_next, SKIP_DP);
        LayoutParams middle = (LayoutParams) playPause.getLayoutParams();
        middle.leftMargin = middle.rightMargin = Ui.dp(context, 14);
        previous.setOnClickListener(v -> command.accept(ProfileContract.MEDIA_PREVIOUS));
        playPause.setOnClickListener(v -> command.accept(ProfileContract.MEDIA_PLAY_PAUSE));
        next.setOnClickListener(v -> command.accept(ProfileContract.MEDIA_NEXT));
        addView(texts, column ? new LayoutParams(-1, 0, 1) : new LayoutParams(0, -2, 1));
        placeControls(false);
        showNothing();
    }

    /** Below the text, or right of it on a wide card. */
    private void placeControls(boolean beside) {
        if (controls.getParent() instanceof LinearLayout parent) parent.removeView(controls);
        controlsBeside = beside;
        title.setMaxLines(column || beside ? 2 : 1);
        LayoutParams params = new LayoutParams(beside ? -2 : -1, -2);
        if (beside) {
            params.leftMargin = Ui.dp(getContext(), 16);
            addView(controls, params);
            return;
        }
        params.topMargin = Ui.dp(getContext(), 16);
        // The picture of the first button, not its target, stands in line with the text.
        if (!column) params.leftMargin = -Ui.dp(getContext(), (SKIP_DP - GLYPH_DP) / 2f);
        texts.addView(controls, params);
    }

    private ImageButton button(int icon, int label, int sizeDp) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int size = Ui.dp(getContext(), sizeDp), pad = Ui.dp(getContext(), (sizeDp - GLYPH_DP) / 2f);
        button.setPadding(pad, pad, pad, pad);
        controls.addView(button, new LayoutParams(size, size));
        return button;
    }

    /** The cover is a square that never takes the place of the text or the controls. */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        boolean beside = !column && w >= Ui.dp(getContext(), BESIDE_DP);
        if (beside != controlsBeside) post(() -> placeControls(beside));
        int pad = 2 * Ui.dp(getContext(), PAD_DP);
        int side = column ? Math.min(w - pad, h - pad - Ui.dp(getContext(), 212)) : Math.min(h - pad, (w - pad) * 2 / 5);
        boolean fits = side >= Ui.dp(getContext(), 72);
        LayoutParams params = (LayoutParams) cover.getLayoutParams();
        if (fits == (cover.getVisibility() == VISIBLE) && (!fits || params.width == side)) return;
        post(() -> {
            params.width = params.height = Math.max(0, side);
            params.rightMargin = column ? 0 : Ui.dp(getContext(), 22);
            params.bottomMargin = column ? Ui.dp(getContext(), 18) : 0;
            cover.setLayoutParams(params);
            Ui.visible(cover, fits);
        });
    }

    /** The host is not ready yet, or this is not the car display. */
    public void showNothing() { message(R.string.nl_music_nothing, 0); }

    /** Without the notification access of NewEra the phone does not tell what it plays. */
    public void showNoAccess() { message(R.string.nl_music_no_access, R.string.nl_music_no_access_hint); }

    private void message(int heading, int hint) {
        text(title, getContext().getString(heading));
        text(detail, hint == 0 ? "" : getContext().getString(hint));
        Ui.visible(controls, false);
        glyph();
    }

    public void showTrack(ProfileNowPlaying track) {
        if (track == null) { showNothing(); return; }
        text(title, track.getTitle());
        text(detail, track.getArtist());
        Ui.visible(controls, true);
        playPause.setImageResource(track.isPlaying() ? R.drawable.nl_pause : R.drawable.nl_play);
        if (track.getArtwork() == null) { glyph(); return; }
        cover.setImageTintList(null);
        cover.setPadding(0, 0, 0, 0);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setImageBitmap(track.getArtwork());
    }

    private void glyph() {
        cover.setScaleType(ImageView.ScaleType.CENTER);
        cover.setImageTintList(ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
        cover.setImageResource(R.drawable.nl_music);
    }

    private static void text(TextView view, String value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
        Ui.visible(view, !value.isEmpty());
    }
}
