package com.newera.launcher.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.os.Process;
import com.newera.launcher.R;
import com.newera.launcher.core.NativeWidgets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Native widget binding, on the phone only. The bind consent and any provider
 * configuration are system and provider screens shown on the phone, never on the car screen.
 * An ID is stored only after binding (and configuration, if declared) succeeds; on any other
 * outcome it is freed.
 */
public final class NativeWidgetFlow {
    /** Shared with the car-screen host so both refer to the same bound IDs. */
    public static final int HOST_ID = 0x0db10;
    public static final int REQUEST_BIND = 31, REQUEST_CONFIGURE = 32;

    private final Activity activity;
    private final Prefs prefs;
    private final AppWidgetHost host;
    private final AppWidgetManager manager;
    private final Runnable changed;
    private int pendingId = -1;
    private AppWidgetProviderInfo pendingInfo;

    public NativeWidgetFlow(Activity activity, Prefs prefs, Runnable changed) {
        this.activity = activity;
        this.prefs = prefs;
        this.changed = changed;
        host = new AppWidgetHost(activity, HOST_ID);
        manager = AppWidgetManager.getInstance(activity);
    }

    public boolean available() { return manager != null; }

    /** Labels of the hosted widgets' providers, in order; a missing provider is named as such. */
    public List<String> hostedLabels() {
        List<String> labels = new ArrayList<>();
        for (NativeWidgets.Entry entry : prefs.nativeWidgets().entries()) {
            AppWidgetProviderInfo info = manager == null ? null : manager.getAppWidgetInfo(entry.id());
            labels.add(info == null ? activity.getString(R.string.nl_native_widget_missing) : info.loadLabel(activity.getPackageManager()));
        }
        return labels;
    }

    public void choose() {
        if (manager == null) return;
        if (prefs.nativeWidgets().isFull()) { toast(R.string.nl_native_widget_full); return; }
        List<AppWidgetProviderInfo> providers = new ArrayList<>(manager.getInstalledProvidersForProfile(Process.myUserHandle()));
        if (providers.isEmpty()) { toast(R.string.nl_native_widget_none); return; }
        providers.sort(Comparator.comparing(p -> p.loadLabel(activity.getPackageManager()).toLowerCase(java.util.Locale.ROOT)));
        String[] labels = new String[providers.size()];
        for (int i = 0; i < labels.length; i++) {
            AppWidgetProviderInfo p = providers.get(i);
            String app = p.provider.getPackageName();
            try { app = String.valueOf(activity.getPackageManager().getApplicationLabel(
                    activity.getPackageManager().getApplicationInfo(p.provider.getPackageName(), 0))); } catch (Exception ignored) { }
            labels[i] = activity.getString(R.string.nl_native_widget_option, p.loadLabel(activity.getPackageManager()), app);
        }
        new AlertDialog.Builder(activity).setTitle(R.string.nl_native_widget_add)
                .setItems(labels, (d, which) -> bind(providers.get(which)))
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    public void remove(int index) {
        NativeWidgets widgets = prefs.nativeWidgets();
        if (index < 0 || index >= widgets.entries().size()) return;
        int id = widgets.entries().get(index).id();
        widgets.remove(id);
        prefs.setNativeWidgets(widgets);
        host.deleteAppWidgetId(id);
        changed.run();
    }

    private void bind(AppWidgetProviderInfo info) {
        cancelPending();
        int id = host.allocateAppWidgetId();
        pendingId = id;
        pendingInfo = info;
        if (manager.bindAppWidgetIdIfAllowed(id, info.getProfile(), info.provider, null)) { configure(); return; }
        // System consent dialog, on the phone.
        Intent consent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
        try { activity.startActivityForResult(consent, REQUEST_BIND); }
        catch (RuntimeException unavailable) { cancelPending(); toast(R.string.nl_native_widget_failed); }
    }

    private void configure() {
        if (pendingInfo != null && pendingInfo.configure != null) {
            try {
                host.startAppWidgetConfigureActivityForResult(activity, pendingId, 0, REQUEST_CONFIGURE, null);
                return;
            } catch (RuntimeException unavailable) {
                cancelPending();
                toast(R.string.nl_native_widget_failed);
                return;
            }
        }
        store();
    }

    private void store() {
        NativeWidgets widgets = prefs.nativeWidgets();
        if (pendingInfo == null || !widgets.add(pendingId, pendingInfo.provider.flattenToString())) {
            cancelPending();
            toast(R.string.nl_native_widget_failed);
            return;
        }
        prefs.setNativeWidgets(widgets);
        pendingId = -1;
        pendingInfo = null;
        toast(R.string.nl_native_widget_added);
        changed.run();
    }

    /** Returns true if the result belonged to this flow. */
    public boolean onActivityResult(int request, int result) {
        if (request != REQUEST_BIND && request != REQUEST_CONFIGURE) return false;
        if (pendingId < 0) return true;
        if (result != Activity.RESULT_OK) { cancelPending(); return true; }
        if (request == REQUEST_BIND) configure(); else store();
        return true;
    }

    private void cancelPending() {
        if (pendingId > 0) host.deleteAppWidgetId(pendingId);
        pendingId = -1;
        pendingInfo = null;
    }

    private void toast(int message) { android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show(); }
}
