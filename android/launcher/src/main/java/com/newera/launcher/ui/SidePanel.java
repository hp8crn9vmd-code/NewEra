package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.headswap.desk.component.api.ProfileContract;
import com.headswap.desk.component.api.ProfileNowPlaying;

import java.util.function.IntConsumer;

/**
 * The 30% column beside the live app window: clock, date, weather and the music card.
 * The host reserves exactly this column when the music panel is enabled.
 */
public final class SidePanel extends LinearLayout {
    private final TextView clock, date, weather, title, artist, hint;
    private final ImageView artwork;
    private final ImageButton previous, playPause, next;
    private final LinearLayout controls;
    private boolean playing;

    public SidePanel(Context context, IntConsumer onCommand) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.color(context, R.color.nl_surface));
        int pad = Ui.dp(context, 16);
        setPadding(pad, pad, pad, pad);

        clock = Ui.text(context, "", 44, true, R.color.nl_text);
        clock.setSingleLine();
        addView(clock);
        date = Ui.text(context, "", 15, false, R.color.nl_text_muted);
        date.setSingleLine();
        date.setPadding(0, Ui.dp(context, 6), 0, 0);
        addView(date);
        weather = Ui.text(context, "", 15, false, R.color.nl_text_muted);
        weather.setSingleLine();
        weather.setPadding(0, Ui.dp(context, 4), 0, 0);
        Ui.visible(weather, false);
        addView(weather);

        View spacer = new View(context);
        addView(spacer, new LayoutParams(1, 0, 1));

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setBackground(Ui.glass(context, 18));
        int cardPad = Ui.dp(context, 14);
        card.setPadding(cardPad, cardPad, cardPad, cardPad);
        addView(card, new LayoutParams(-1, -2));

        TextView header = Ui.text(context, context.getString(R.string.nl_music_title), 12, true, R.color.nl_accent);
        header.setLetterSpacing(0.08f);
        card.addView(header);

        artwork = new ImageView(context);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(Ui.rounded(Ui.color(context, R.color.nl_outline), Ui.dp(context, 12)));
        artwork.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(context, 12));
            }
        });
        artwork.setClipToOutline(true);
        LayoutParams art = new LayoutParams(-1, 0);
        art.topMargin = Ui.dp(context, 10);
        card.addView(artwork, art);
        title = Ui.text(context, "", 17, true, R.color.nl_text);
        title.setSingleLine();
        title.setPadding(0, Ui.dp(context, 10), 0, 0);
        card.addView(title);
        artist = Ui.text(context, "", 14, false, R.color.nl_text_muted);
        artist.setSingleLine();
        artist.setPadding(0, Ui.dp(context, 4), 0, 0);
        card.addView(artist);
        hint = Ui.text(context, "", 13, false, R.color.nl_text_muted);
        hint.setMaxLines(3);
        card.addView(hint);

        controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, Ui.dp(context, 8), 0, 0);
        previous = Ui.iconButton(context, R.drawable.nl_previous, R.string.nl_music_previous);
        playPause = Ui.iconButton(context, R.drawable.nl_play, R.string.nl_music_play_pause);
        next = Ui.iconButton(context, R.drawable.nl_next, R.string.nl_music_next);
        playPause.setBackground(Ui.pressable(context, Ui.color(context, R.color.nl_accent_dim), Ui.dp(context, 28)));
        int size = Ui.dp(context, 52);
        controls.addView(previous, new LayoutParams(size, size, 1));
        controls.addView(playPause, new LayoutParams(size, size, 1));
        controls.addView(next, new LayoutParams(size, size, 1));
        card.addView(controls, new LayoutParams(-1, -2));
        previous.setOnClickListener(v -> onCommand.accept(ProfileContract.MEDIA_PREVIOUS));
        playPause.setOnClickListener(v -> onCommand.accept(ProfileContract.MEDIA_PLAY_PAUSE));
        next.setOnClickListener(v -> onCommand.accept(ProfileContract.MEDIA_NEXT));
        showAccess(false);
    }

    /** Keep the artwork square and bounded so the text and controls always fit on short screens. */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        int inner = w - getPaddingLeft() - getPaddingRight() - 2 * Ui.dp(getContext(), 14);
        int side = Math.max(0, Math.min(Math.min(inner, Ui.dp(getContext(), 112)), h - Ui.dp(getContext(), 300)));
        LayoutParams params = (LayoutParams) artwork.getLayoutParams();
        if (params.height != side) {
            params.height = side;
            post(() -> artwork.setLayoutParams(params));
        }
    }

    public void setTime(CharSequence time, CharSequence day) {
        if(!android.text.TextUtils.equals(clock.getText(),time))clock.setText(time);
        if(!android.text.TextUtils.equals(date.getText(),day))date.setText(day);
    }

    public void setWeather(String line) {
        weather.setText(line == null ? "" : line);
        Ui.visible(weather, line != null && !line.isEmpty());
    }

    /** Without music permission the card explains how to grant it and hides the controls. */
    public void showAccess(boolean allowed) {
        Ui.visible(controls, allowed);
        if (!allowed) {
            Ui.visible(artwork, false);
            artwork.setImageDrawable(null);
            playing = false;
            playPause.setImageResource(R.drawable.nl_play);
            title.setText("");
            artist.setText("");
            hint.setText(R.string.nl_music_no_access);
            Ui.visible(hint, true);
        }
    }

    public void showTrack(ProfileNowPlaying track) {
        Ui.visible(hint, track == null);
        if (track == null) {
            title.setText("");
            artist.setText("");
            hint.setText(R.string.nl_music_nothing);
            artwork.setImageDrawable(null);
            Ui.visible(artwork, false);
            playing = false;
        } else {
            Ui.visible(artwork, true);
            title.setText(track.getTitle());
            artist.setText(track.getArtist());
            Bitmap art = track.getArtwork();
            if (art != null) {
                artwork.setImageTintList(null);
                artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
                artwork.setImageBitmap(art);
            } else {
                artwork.setImageResource(R.drawable.nl_music);
                artwork.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                artwork.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
            }
            playing = track.isPlaying();
        }
        playPause.setImageResource(playing ? R.drawable.nl_pause : R.drawable.nl_play);
    }
}
