package com.newera.launcher.ui;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.headswap.desk.component.api.ProfileNowPlaying;
import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.HostObservation;
import com.newera.launcher.core.PhoneNetwork;
import com.newera.launcher.core.WeatherPlace;
import com.newera.launcher.core.WidgetLayout;
import com.newera.launcher.settings.Prefs;

import java.util.EnumSet;
import java.util.List;

/**
 * What a driver needs without opening the app list. The cards fill the page, whatever its size. Nothing
 * here repeats the dock: the time and the apps of the dock are not shown a second time.
 */
public final class HomePage extends ScrollView {
    public interface Actions {
        void map();
        void openPhone();
        void openVoice();
        void open(AppEntry app);
        void media(int command);
    }

    private final Prefs prefs;
    private final LinearLayout content, nativeWidgets, weather, connection;
    private final PageRows cards;
    private final AppCard navigation, phone, voice;
    private final AppsCard apps;
    private final MusicCard music;
    private final TextView temperature, sky, town, launcherState, phoneNetwork;
    private List<AppWidgetHostView> nativeViews = List.of();
    private List<Integer> nativeHeights = List.of();
    private WidgetLayout layout;
    private WidgetLayout.RenderPlan rendered;
    private boolean musicBeside;

    public HomePage(Context context, IconCache icons, Actions actions) {
        super(context);
        prefs = new Prefs(context);
        layout = prefs.widgetLayout();
        setFillViewport(true);
        setVerticalScrollBarEnabled(false);
        setBackground(Ui.workspaceBackdrop(context));
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 12);
        content.setPadding(pad, pad, pad, pad);
        addView(content, new LayoutParams(-1, -2));
        cards = new PageRows(context);
        content.addView(cards, new LinearLayout.LayoutParams(-1, -2, 1));
        nativeWidgets = new LinearLayout(context);
        nativeWidgets.setOrientation(LinearLayout.VERTICAL);
        content.addView(nativeWidgets, new LinearLayout.LayoutParams(-1, -2));

        navigation = new AppCard(context, icons, R.string.nl_role_map, R.string.nl_role_choose, R.drawable.nl_map, actions::map).withStreets();
        phone = new AppCard(context, icons, R.string.nl_role_phone, R.string.nl_role_choose, R.drawable.nl_phone, actions::openPhone);
        voice = new AppCard(context, icons, R.string.nl_role_voice, R.string.nl_role_choose, R.drawable.nl_mic, actions::openVoice);
        apps = new AppsCard(context, icons, actions::open);
        music = new MusicCard(context, false, actions::media);

        weather = card(context);
        temperature = Ui.text(context, "", 40, false, R.color.nl_text);
        weather.addView(temperature);
        sky = Ui.text(context, "", 18, false, R.color.nl_text);
        sky.setMaxLines(2);
        sky.setPadding(0, Ui.dp(context, 8), 0, 0);
        weather.addView(sky);
        town = Ui.text(context, "", 15, false, R.color.nl_text_muted);
        town.setSingleLine();
        town.setPadding(0, Ui.dp(context, 4), 0, 0);
        weather.addView(town);

        connection = card(context);
        connection.addView(Ui.text(context, context.getString(R.string.nl_name), 15, false, R.color.nl_text_muted));
        launcherState = Ui.text(context, context.getString(R.string.nl_connection_inactive), 21, true, R.color.nl_text);
        launcherState.setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 14));
        connection.addView(launcherState);
        phoneNetwork = Ui.text(context, context.getString(R.string.nl_phone_network_unknown), 15, false, R.color.nl_text_muted);
        phoneNetwork.setMaxLines(3);
        connection.addView(phoneNetwork);
        setWeather(null);
    }

    private static LinearLayout card(Context context) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setBackground(Ui.glass(context, Ui.CARD_RADIUS_DP));
        int pad = Ui.dp(context, 20);
        view.setPadding(pad, pad, pad, pad);
        return view;
    }

    // ---------------------------------------------------------------- content

    public void setNavigation(AppEntry app) { navigation.bind(app); }
    public void setPhoneApp(AppEntry app) { phone.bind(app); }
    public void setVoiceApp(AppEntry app) { voice.bind(app); }
    public void setApps(List<AppEntry> list) { apps.show(list); }

    public void setMusic(ProfileNowPlaying track) { music.showTrack(track); }
    public void clearMusic() { music.showNothing(); }
    public void setMusicDenied() { music.showNoAccess(); }

    /** "24° Clear": the number is what the driver looks for. */
    public void setWeather(String line) {
        int space = line == null ? -1 : line.indexOf(' ');
        boolean known = line != null && !line.isEmpty();
        Ui.visible(temperature, known);
        temperature.setText(!known ? "" : space < 0 ? line : line.substring(0, space));
        sky.setText(!known ? getContext().getString(R.string.nl_widget_weather_unavailable)
                : space < 0 ? "" : line.substring(space + 1));
        WeatherPlace place = prefs.weatherPlace();
        town.setText(place == null ? "" : place.name());
        renderCards();
    }

    public void setConnectionStatus(HostObservation state) {
        set(launcherState, getContext().getString(switch (state) {
            case INACTIVE -> R.string.nl_connection_inactive;
            case STANDALONE -> R.string.nl_connection_standalone;
            case UNSUPPORTED -> R.string.nl_connection_unsupported;
            case WAITING -> R.string.nl_connection_waiting;
            case ACCEPTED -> R.string.nl_connection_accepted;
            case UNCONFIRMED -> R.string.nl_connection_unconfirmed;
        }));
    }

    public void setPhoneNetwork(PhoneNetwork.State state) {
        Context context = getContext();
        if (state == null) set(phoneNetwork, context.getString(R.string.nl_phone_network_unknown));
        else if (state.transport() == PhoneNetwork.Transport.NONE) set(phoneNetwork, context.getString(R.string.nl_phone_network_none));
        else {
            int transport = switch (state.transport()) {
                case WIFI -> R.string.nl_phone_network_wifi;
                case CELLULAR -> R.string.nl_phone_network_cellular;
                case ETHERNET -> R.string.nl_phone_network_ethernet;
                default -> R.string.nl_phone_network_other;
            };
            set(phoneNetwork, context.getString(state.validated() ? R.string.nl_phone_network_validated
                    : R.string.nl_phone_network_unvalidated, context.getString(transport)));
        }
    }

    private static void set(TextView view, String text) { if (!view.getText().toString().equals(text)) view.setText(text); }

    // ---------------------------------------------------------------- arrangement

    public boolean showsWeather() { return shows(WidgetLayout.Kind.WEATHER); }
    public boolean showsMusic() { return !musicBeside && shows(WidgetLayout.Kind.MUSIC); }

    private boolean shows(WidgetLayout.Kind kind) {
        return layout.widgets().stream().anyMatch(widget -> widget.kind() == kind && widget.visible());
    }

    /** The column beside the page already shows the music. */
    public void setMusicBeside(boolean beside) {
        if (musicBeside == beside) return;
        musicBeside = beside;
        renderCards();
    }

    public void reloadLayout() {
        layout = prefs.widgetLayout();
        renderCards();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw) { post(this::renderCards); post(this::renderNativeWidgets); }
        int dp = innerDp();
        // Lets the phone show the same arrangement; a width only, no identity.
        if (dp > 0 && dp != prefs.homeWidthDp()) prefs.setHomeWidthDp(dp);
    }

    public int innerDp() {
        int inner = Math.max(0, getWidth() - content.getPaddingLeft() - content.getPaddingRight());
        return (int) (inner / getResources().getDisplayMetrics().density);
    }

    private void renderCards() {
        EnumSet<WidgetLayout.Kind> absent = EnumSet.noneOf(WidgetLayout.Kind.class);
        if (!prefs.weather() || prefs.weatherPlace() == null) absent.add(WidgetLayout.Kind.WEATHER);
        if (musicBeside) absent.add(WidgetLayout.Kind.MUSIC);
        WidgetLayout.RenderPlan plan = layout.renderPlan(innerDp(), absent);
        if (plan.equals(rendered)) return;
        rendered = plan;
        for (View view : new View[]{navigation, music, phone, apps, weather, voice, connection})
            if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
        cards.removeAllViews();
        int gap = Ui.dp(getContext(), 6);
        LinearLayout row = null;
        int current = -1;
        for (WidgetLayout.Cell cell : plan.cells()) {
            if (cell.row() != current) {
                current = cell.row();
                row = new LinearLayout(getContext());
                row.setBaselineAligned(false);
                boolean tall = plan.cells().stream().anyMatch(other -> other.row() == cell.row()
                        && (other.kind() == WidgetLayout.Kind.MUSIC || other.kind() == WidgetLayout.Kind.NAVIGATION));
                cards.add(row, tall ? 3 : 2);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, cell.span());
            params.setMargins(gap, gap, gap, gap);
            row.addView(view(cell.kind()), params);
        }
    }

    private View view(WidgetLayout.Kind kind) {
        return switch (kind) {
            case NAVIGATION -> navigation;
            case MUSIC -> music;
            case PHONE -> phone;
            case APPS -> apps;
            case WEATHER -> weather;
            case VOICE -> voice;
            case CONNECTION -> connection;
        };
    }

    /**
     * Android widgets, below the cards, one full-width row each at the provider's
     * bounded minimum height. The views come from the system host; nothing is drawn in their place.
     */
    public void setNativeWidgets(List<AppWidgetHostView> views, List<Integer> heightsDp) {
        nativeViews = List.copyOf(views);
        nativeHeights = List.copyOf(heightsDp);
        renderNativeWidgets();
    }

    private void renderNativeWidgets() {
        nativeWidgets.removeAllViews();
        int inner = innerDp(), gap = Ui.dp(getContext(), 6);
        for (int i = 0; i < nativeViews.size(); i++) {
            AppWidgetHostView view = nativeViews.get(i);
            if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
            int height = nativeHeights.get(i);
            // Tell the provider the size it is drawn at, so responsive layouts can choose.
            if (inner > 12) view.updateAppWidgetSize(new android.os.Bundle(), List.of(new android.util.SizeF(inner - 12, height)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.dp(getContext(), height));
            params.setMargins(gap, gap, gap, gap);
            nativeWidgets.addView(view, params);
        }
    }
}
