package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.FavoriteGridPlan;
import com.newera.launcher.core.WidgetLayout;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The launcher's own page under the app window: navigation shortcut and favorite apps. */
public final class HomePage extends ScrollView {
    private final LinearLayout content, navigation, widgets, favoritesCard, clockCard, weatherCard;
    private final TextView clock, date, weather;
    private final MusicWidget music;
    private final AppShortcutWidget voiceCard, phoneCard;
    private final LinearLayout connectionCard;
    private final TextView connectionStatus;
    private TextView phoneNetwork;
    private final com.newera.launcher.settings.Prefs prefs;
    private WidgetLayout layout;
    private final ImageView navigationIcon;
    private final TextView navigationLabel, favoritesEmpty;
    private LinearLayout nativeWidgets;
    private List<android.appwidget.AppWidgetHostView> nativeViews=List.of();
    private List<Integer> nativeHeights=List.of();
    private final GridLayout grid;
    private final IconCache icons;
    private final Consumer<AppEntry> open;
    private List<AppEntry> shown = List.of();
    private FavoriteGridPlan renderedGrid;
    private WidgetLayout.RenderPlan renderedWidgets;

    public HomePage(Context context, IconCache icons, Runnable onNavigation, Consumer<AppEntry> open, java.util.function.IntConsumer mediaCommand, Runnable onVoice, Runnable onPhone) {
        super(context);
        this.icons = icons;
        this.open = open;
        prefs=new com.newera.launcher.settings.Prefs(context);
        layout=prefs.widgetLayout();
        setFillViewport(true);
        setBackground(Ui.workspaceBackdrop(context));
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 20);
        content.setPadding(pad, pad, pad, pad);
        addView(content, new LayoutParams(-1, -2));

        widgets=new LinearLayout(context);widgets.setOrientation(LinearLayout.VERTICAL);
        content.addView(widgets,new LinearLayout.LayoutParams(-1,-2));
        nativeWidgets=new LinearLayout(context);nativeWidgets.setOrientation(LinearLayout.VERTICAL);
        content.addView(nativeWidgets,new LinearLayout.LayoutParams(-1,-2));

        navigation = new LinearLayout(context);
        navigation.setGravity(Gravity.CENTER_VERTICAL);
        navigation.setBackground(Ui.glassPressable(context,20));
        navigation.setFocusable(true);
        int np = Ui.dp(context, 18);
        navigation.setPadding(np, np, np, np);
        navigation.setOnClickListener(v -> onNavigation.run());
        navigationIcon = new ImageView(context);
        int iconSize = Ui.dp(context, 48);
        navigation.addView(navigationIcon, new LinearLayout.LayoutParams(iconSize, iconSize));
        Ui.iconFeedback(navigationIcon);
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.dp(context, 16), 0, 0, 0);
        TextView heading = Ui.text(context, context.getString(R.string.nl_home_navigation), 12, true, R.color.nl_accent);
        heading.setLetterSpacing(0.08f);
        texts.addView(heading);
        navigationLabel = Ui.text(context, "", 20, true, R.color.nl_text);
        navigationLabel.setPadding(0, Ui.dp(context, 4), 0, 0);
        navigationLabel.setMaxLines(2);
        texts.addView(navigationLabel);
        navigation.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        clockCard=card(context);
        clock=Ui.text(context,"",44,false,R.color.nl_text);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-light",android.graphics.Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");clock.setSingleLine();clockCard.addView(clock);
        date=Ui.text(context,"",16,false,R.color.nl_text_muted);date.setPadding(0,Ui.dp(context,4),0,0);clockCard.addView(date);
        weatherCard=card(context);
        weatherCard.addView(Ui.text(context,context.getString(R.string.nl_widget_weather),14,true,R.color.nl_text));
        weather=Ui.text(context,context.getString(R.string.nl_widget_weather_unavailable),16,false,R.color.nl_text_muted);weatherCard.addView(weather);
        music = new MusicWidget(context, mediaCommand);
        voiceCard=new AppShortcutWidget(context,icons,R.string.nl_widget_voice,R.string.nl_widget_voice_unset,onVoice);
        phoneCard=new AppShortcutWidget(context,icons,R.string.nl_widget_phone,R.string.nl_widget_phone_unset,onPhone);
        connectionCard=card(context);
        connectionCard.addView(Ui.text(context,context.getString(R.string.nl_widget_connection),14,true,R.color.nl_accent));
        connectionStatus=Ui.text(context,context.getString(R.string.nl_connection_inactive),16,false,R.color.nl_text);
        connectionStatus.setMaxLines(4);
        connectionCard.addView(connectionStatus);
        phoneNetwork=Ui.text(context,context.getString(R.string.nl_phone_network_unknown),14,false,R.color.nl_text_muted);
        phoneNetwork.setPadding(0,Ui.dp(context,6),0,0);
        connectionCard.addView(phoneNetwork);
        TextView scope=Ui.text(context,context.getString(R.string.nl_connection_scope),12,false,R.color.nl_text_muted);
        connectionCard.addView(scope);
        favoritesCard=card(context);

        TextView favoritesTitle = Ui.text(context, context.getString(R.string.nl_home_favorites), 12, true, R.color.nl_text_muted);
        favoritesTitle.setLetterSpacing(0.08f);
        favoritesTitle.setPadding(Ui.dp(context, 4), Ui.dp(context, 4), 0, Ui.dp(context, 10));
        favoritesCard.addView(favoritesTitle);
        favoritesEmpty = Ui.text(context, context.getString(R.string.nl_home_favorites_empty), 15, false, R.color.nl_text_muted);
        favoritesEmpty.setPadding(Ui.dp(context, 4), 0, 0, 0);
        favoritesCard.addView(favoritesEmpty);
        grid = new GridLayout(context);
        favoritesCard.addView(grid,new LinearLayout.LayoutParams(-1,-2));
        favoritesCard.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)post(()->rebuildGrid(favoritesCard.getWidth()));});
        renderWidgets();
    }

    public void setNavigation(AppEntry app) {
        if (app == null) {
            navigationIcon.setTag(null); // Invalidate any pending icon load.
            navigationIcon.setImageResource(R.drawable.nl_map);
            navigationIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
            navigationLabel.setText(R.string.nl_home_navigation_unset);
        } else {
            navigationIcon.setImageTintList(null);
            icons.into(navigationIcon, app.component);
            navigationLabel.setText(getContext().getString(R.string.nl_home_open_map, app.label));
        }
    }

    public void setConnectionStatus(com.newera.launcher.core.HostObservation state) {
        int label=switch(state){
            case INACTIVE->R.string.nl_connection_inactive;
            case STANDALONE->R.string.nl_connection_standalone;
            case UNSUPPORTED->R.string.nl_connection_unsupported;
            case WAITING->R.string.nl_connection_waiting;
            case ACCEPTED->R.string.nl_connection_accepted;
            case UNCONFIRMED->R.string.nl_connection_unconfirmed;
        };
        if(!connectionStatus.getText().toString().equals(getContext().getString(label)))connectionStatus.setText(label);
    }

    public void setPhoneNetwork(com.newera.launcher.core.PhoneNetwork.State state) {
        Context context=getContext();
        String text;
        if(state==null)text=context.getString(R.string.nl_phone_network_unknown);
        else if(state.transport()==com.newera.launcher.core.PhoneNetwork.Transport.NONE)text=context.getString(R.string.nl_phone_network_none);
        else{
            int transport=switch(state.transport()){
                case WIFI->R.string.nl_phone_network_wifi;case CELLULAR->R.string.nl_phone_network_cellular;
                case ETHERNET->R.string.nl_phone_network_ethernet;default->R.string.nl_phone_network_other;};
            text=context.getString(state.validated()?R.string.nl_phone_network_validated:R.string.nl_phone_network_unvalidated,context.getString(transport));
        }
        if(!phoneNetwork.getText().toString().equals(text))phoneNetwork.setText(text);
    }

    public void setVoiceApp(AppEntry app) { voiceCard.bind(app); }
    public void setPhoneApp(AppEntry app) { phoneCard.bind(app); }

    public void setFavorites(List<AppEntry> apps) {
        shown = List.copyOf(apps);
        Ui.visible(favoritesEmpty, apps.isEmpty());
        rebuildGrid(favoritesCard.getWidth());
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw) { post(this::renderWidgets); post(this::renderNativeWidgets); }
        int inner = Math.max(0, w - content.getPaddingLeft() - content.getPaddingRight());
        int dp = (int) (inner / getResources().getDisplayMetrics().density);
        // Lets the phone editor preview the car-screen grid; a width only, no identity.
        if (dp > 0 && dp != prefs.homeWidthDp()) prefs.setHomeWidthDp(dp);
    }

    private LinearLayout card(Context context){
        LinearLayout view=new LinearLayout(context);view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(Ui.glass(context,18));view.setGravity(Gravity.CENTER_VERTICAL);int pad=Ui.dp(context,16);view.setPadding(pad,pad,pad,pad);
        return view;
    }
    public boolean weatherEnabled() { return layout.widgets().stream().anyMatch(w -> w.kind()==WidgetLayout.Kind.WEATHER && w.visible()); }
    public boolean musicEnabled() { return layout.widgets().stream().anyMatch(w -> w.kind()==WidgetLayout.Kind.MUSIC && w.visible()); }
    public void clearMusic(boolean allowed) { music.clear(allowed); }
    public void setMusic(com.headswap.desk.component.api.ProfileNowPlaying track) { music.showTrack(track); }
    /** Driving state is unknown, so the car-screen editor needs the driver's statement each time. */
    private void openEditorSafely(Context context,int dp){
        var decision=com.newera.launcher.core.EditingContext.decide(
                com.newera.launcher.core.EditingContext.Surface.CAR_SCREEN,
                com.newera.launcher.core.EditingContext.current());
        switch(decision){
            case ALLOW->WidgetEditor.open(context,layout,dp,prefs::setWidgetLayout,this::previewText);
            case BLOCK->{}
            case CONFIRM_PARKED->new android.app.AlertDialog.Builder(context).setTitle(R.string.nl_widget_edit)
                    .setMessage(R.string.nl_widget_edit_parked_message)
                    .setPositiveButton(R.string.nl_widget_edit_parked_confirm,(d,w)->{
                        if(isAttachedToWindow())WidgetEditor.open(context,prefs.widgetLayout(),dp,prefs::setWidgetLayout,this::previewText);
                    })
                    .setNegativeButton(R.string.nl_action_cancel,null).show();
        }
    }

    /** Real preview: what each widget shows now, from the same views. */
    public String previewText(WidgetLayout.Kind kind){
        return switch(kind){
            case CLOCK->com.newera.launcher.core.WidgetPreviewText.join(clock.getText(),date.getText());
            case NAVIGATION->com.newera.launcher.core.WidgetPreviewText.clip(navigationLabel.getText());
            case FAVORITES->com.newera.launcher.core.WidgetPreviewText.favorites(
                    shown.stream().map(app->app.label).collect(java.util.stream.Collectors.toList()),2);
            case WEATHER->com.newera.launcher.core.WidgetPreviewText.clip(weather.getText());
            case MUSIC->music.previewText();
            case VOICE->voiceCard.previewText();
            case PHONE->phoneCard.previewText();
            case CONNECTION->com.newera.launcher.core.WidgetPreviewText.join(connectionStatus.getText(),phoneNetwork.getText());
        };
    }

    /**
     * Android widgets, below the built-in grid, one full-width row each at the provider's
     * bounded minimum height. The views come from the system host; nothing is drawn in their place.
     */
    public void setNativeWidgets(List<android.appwidget.AppWidgetHostView> views,List<Integer> heightsDp){
        nativeViews=List.copyOf(views);nativeHeights=List.copyOf(heightsDp);
        renderNativeWidgets();
    }

    private void renderNativeWidgets(){
        nativeWidgets.removeAllViews();
        int inner=Math.max(0,getWidth()-content.getPaddingLeft()-content.getPaddingRight());
        float density=getResources().getDisplayMetrics().density;
        for(int i=0;i<nativeViews.size();i++){
            var view=nativeViews.get(i);
            if(view.getParent() instanceof ViewGroup parent)parent.removeView(view);
            int height=nativeHeights.get(i);
            if(inner>0){
                // Tell the provider the size it is drawn at, so responsive layouts can choose.
                var size=new android.util.SizeF(inner/density-8,height);
                view.updateAppWidgetSize(new android.os.Bundle(),List.of(size));
            }
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Ui.dp(getContext(),height));
            p.setMargins(Ui.dp(getContext(),4),Ui.dp(getContext(),8),Ui.dp(getContext(),4),0);
            nativeWidgets.addView(view,p);
        }
    }

    public void reloadLayout(){layout=prefs.widgetLayout();renderWidgets();}

    /** Opened from the More menu, so that the whole page is for the widgets themselves. */
    public void edit(){
        int inner=Math.max(0,getWidth()-content.getPaddingLeft()-content.getPaddingRight());
        openEditorSafely(getContext(),(int)(inner/getResources().getDisplayMetrics().density));
    }
    public void setTime(CharSequence time,CharSequence day){
        if(!android.text.TextUtils.equals(clock.getText(),time))clock.setText(time);
        if(!android.text.TextUtils.equals(date.getText(),day))date.setText(day);
    }
    public void setWeather(String value){weather.setText(value==null||value.isEmpty()?getContext().getString(R.string.nl_widget_weather_unavailable):value);}
    private void renderWidgets(){
        int inner=Math.max(0,getWidth()-content.getPaddingLeft()-content.getPaddingRight());
        int dp=(int)(inner/getResources().getDisplayMetrics().density);
        WidgetLayout.RenderPlan plan=layout.renderPlan(dp);
        if(plan.equals(renderedWidgets))return;
        for(View view:new View[]{clockCard,navigation,favoritesCard,weatherCard,music,voiceCard,connectionCard,phoneCard}){
            if(view.getParent() instanceof ViewGroup parent)parent.removeView(view);
        }
        widgets.removeAllViews();
        renderedWidgets=plan;
        int columns=plan.columns();
        LinearLayout row=null;int lastRow=-1,used=0;LinearLayout.LayoutParams last=null;
        for(var cell:plan.cells()){
            if(cell.row()!=lastRow){
                // No hole at the end of a row: its last widget takes the space that is left.
                if(last!=null)last.weight+=columns-used;
                row=new LinearLayout(getContext());
                LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=Ui.dp(getContext(),8);
                widgets.addView(row,rp);lastRow=cell.row();used=0;
            }
            View view=switch(cell.kind()){case CLOCK->clockCard;case NAVIGATION->navigation;case FAVORITES->favoritesCard;case WEATHER->weatherCard;case MUSIC->music;case VOICE->voiceCard;case CONNECTION->connectionCard;case PHONE->phoneCard;};
            LinearLayout.LayoutParams p=last=new LinearLayout.LayoutParams(0,-1,cell.span());p.setMargins(Ui.dp(getContext(),4),0,Ui.dp(getContext(),4),0);
            row.addView(view,p);used+=cell.span();
        }
        if(last!=null)last.weight+=columns-used;
    }

    private void rebuildGrid(int width) {
        int inner = width - favoritesCard.getPaddingLeft() - favoritesCard.getPaddingRight();
        List<FavoriteGridPlan.Entry> entries = new ArrayList<>(shown.size());
        for (AppEntry app : shown) entries.add(new FavoriteGridPlan.Entry(app.key, app.label));
        FavoriteGridPlan next = FavoriteGridPlan.measure(inner, Ui.dp(getContext(), 124), entries);
        if (next.equals(renderedGrid)) return;
        grid.removeAllViews();
        renderedGrid = next;
        if (next.entries().isEmpty()) return;
        grid.setColumnCount(next.columns());
        int cell = next.cellWidth(), gap = Ui.dp(getContext(), 4);
        for (AppEntry app : shown) {
            AppTile tile = new AppTile(getContext(), icons, app, 52);
            tile.setOnClickListener(v -> open.accept(app));
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = cell - 2 * gap;
            params.height = LayoutParams.WRAP_CONTENT;
            params.setMargins(gap, 0, gap, 0);
            grid.addView(tile, params);
        }
    }
}
