package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

/** Reusable shortcut to a catalog-selected public launcher activity. */
public final class AppShortcutWidget extends LinearLayout {
    private final IconCache icons;
    private final int unsetLabel;
    private final ImageView icon;
    private final TextView label;

    public AppShortcutWidget(Context context, IconCache icons, int heading, int unsetLabel, Runnable open) {
        super(context);
        this.icons=icons;
        this.unsetLabel=unsetLabel;
        setOrientation(VERTICAL);
        setBackground(Ui.glassPressable(context,18));
        int pad=Ui.dp(context,16);
        setPadding(pad,pad,pad,pad);
        setFocusable(true);
        setOnClickListener(v->open.run());
        addView(Ui.text(context,context.getString(heading),14,true,R.color.nl_accent));
        LinearLayout row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        icon=new ImageView(context);
        int size=Ui.dp(context,40);
        row.addView(icon,new LayoutParams(size,size));
        label=Ui.text(context,"",16,false,R.color.nl_text);
        label.setMaxLines(3);
        label.setPadding(Ui.dp(context,12),0,0,0);
        row.addView(label,new LayoutParams(0,-2,1));
        addView(row,new LayoutParams(-1,-2));
        bind(null);
    }

    /** Editor preview: the label shown now. */
    public String previewText() { return com.newera.launcher.core.WidgetPreviewText.clip(label.getText()); }

    public void bind(AppEntry app) {
        if(app==null){
            icon.setTag(null);
            icon.setImageResource(R.drawable.nl_apps);
            icon.setImageTintList(ColorStateList.valueOf(Ui.color(getContext(),R.color.nl_text_muted)));
            label.setText(unsetLabel);
        }else{
            icon.setImageTintList(null);
            icons.into(icon,app.component);
            label.setText(getContext().getString(R.string.nl_widget_voice_open,app.label));
        }
    }
}
