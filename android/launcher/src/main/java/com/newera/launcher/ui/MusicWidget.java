package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.newera.launcher.R;
import com.headswap.desk.component.api.ProfileContract;
import com.headswap.desk.component.api.ProfileNowPlaying;
import java.util.function.IntConsumer;

/** Compact home widget using only the host's observed media snapshot. */
public final class MusicWidget extends LinearLayout {
    private final TextView title, artist, status;
    private final ImageButton previous, playPause, next;
    private final LinearLayout controls;

    public MusicWidget(Context context, IntConsumer command) {
        super(context);
        setOrientation(VERTICAL);
        setBackground(Ui.glass(context,18));
        setGravity(Gravity.CENTER_VERTICAL);
        int pad=Ui.dp(context,16);
        setPadding(pad,pad,pad,pad);
        addView(Ui.text(context,context.getString(R.string.nl_widget_music),14,true,R.color.nl_accent));
        title=Ui.text(context,"",17,true,R.color.nl_text);
        title.setMaxLines(2);
        addView(title);
        artist=Ui.text(context,"",14,false,R.color.nl_text_muted);
        artist.setMaxLines(2);
        addView(artist);
        status=Ui.text(context,"",14,false,R.color.nl_text_muted);
        addView(status);
        controls=new LinearLayout(context);
        controls.setGravity(Gravity.CENTER);
        previous=Ui.iconButton(context,R.drawable.nl_previous,R.string.nl_music_previous);
        playPause=Ui.iconButton(context,R.drawable.nl_play,R.string.nl_music_play_pause);
        next=Ui.iconButton(context,R.drawable.nl_next,R.string.nl_music_next);
        int size=Ui.dp(context,48);
        for(ImageButton button:new ImageButton[]{previous,playPause,next})
            controls.addView(button,new LayoutParams(0,size,1));
        addView(controls,new LayoutParams(-1,-2));
        previous.setOnClickListener(v->command.accept(ProfileContract.MEDIA_PREVIOUS));
        playPause.setOnClickListener(v->command.accept(ProfileContract.MEDIA_PLAY_PAUSE));
        next.setOnClickListener(v->command.accept(ProfileContract.MEDIA_NEXT));
        clear(false);
    }

    /** Editor preview: the track shown now, or the current status. */
    public String previewText() {
        String track = com.newera.launcher.core.WidgetPreviewText.join(title.getText(), artist.getText());
        return track != null ? track : com.newera.launcher.core.WidgetPreviewText.clip(status.getText());
    }

    public void clear(boolean allowed) {
        title.setText("");
        artist.setText("");
        Ui.visible(title,false);
        Ui.visible(artist,false);
        Ui.visible(controls,false);
        playPause.setImageResource(R.drawable.nl_play);
        status.setText(allowed?R.string.nl_widget_music_waiting:R.string.nl_widget_music_disconnected);
        Ui.visible(status,true);
    }

    public void showTrack(ProfileNowPlaying track) {
        if(track==null){
            clear(true);
            status.setText(R.string.nl_music_nothing);
            return;
        }
        title.setText(track.getTitle());
        artist.setText(track.getArtist());
        Ui.visible(title,true);
        Ui.visible(artist,!track.getArtist().isEmpty());
        Ui.visible(status,false);
        Ui.visible(controls,true);
        playPause.setImageResource(track.isPlaying()?R.drawable.nl_pause:R.drawable.nl_play);
    }
}
