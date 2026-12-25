package com.newera.launcher.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.telecom.TelecomManager;

import com.newera.launcher.apps.AppEntry;

import java.util.List;

/**
 * Starts with the map and phone apps that Android already uses, so the first drive needs no setup.
 * A choice of the user, "None" included, is never changed.
 */
public final class FirstChoices {
    private FirstChoices() {}

    public static void apply(Context context, Prefs prefs, List<AppEntry> apps) {
        if (!prefs.navigationChosen()) {
            ComponentName map = inCatalog(apps, defaultMap(context.getPackageManager()));
            if (map != null) prefs.setNavigationApp(map);
        }
        if (!prefs.phoneChosen()) {
            TelecomManager telecom = context.getSystemService(TelecomManager.class);
            ComponentName phone = inCatalog(apps, telecom == null ? null : telecom.getDefaultDialerPackage());
            if (phone != null) prefs.setPhoneApp(phone);
        }
    }

    /** Apps to begin with on Home, before the driver has opened any: music, messages, and so on. */
    public static List<String> starters(Context context, List<AppEntry> apps) {
        PackageManager pm = context.getPackageManager();
        List<String> found = new java.util.ArrayList<>();
        for (String category : new String[]{Intent.CATEGORY_APP_MUSIC, Intent.CATEGORY_APP_MESSAGING,
                Intent.CATEGORY_APP_CONTACTS, Intent.CATEGORY_APP_CALENDAR, Intent.CATEGORY_APP_BROWSER}) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo one : pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))) {
                ComponentName app = inCatalog(apps, one.activityInfo.packageName);
                if (app != null && !found.contains(app.flattenToString())) { found.add(app.flattenToString()); break; }
            }
        }
        return List.copyOf(found);
    }

    /** Null when the phone has several map apps and the user has not told Android which one to prefer. */
    private static String defaultMap(PackageManager pm) {
        Intent maps = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS);
        List<ResolveInfo> all = pm.queryIntentActivities(maps, PackageManager.ResolveInfoFlags.of(0));
        if (all.size() == 1) return all.get(0).activityInfo.packageName;
        ResolveInfo preferred = pm.resolveActivity(maps, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY));
        if (preferred == null) return null;
        for (ResolveInfo one : all) if (one.activityInfo.packageName.equals(preferred.activityInfo.packageName)) return one.activityInfo.packageName;
        return null; // The chooser of Android, not a map.
    }

    private static ComponentName inCatalog(List<AppEntry> apps, String packageName) {
        if (packageName != null) for (AppEntry app : apps) if (app.component.getPackageName().equals(packageName)) return app.component;
        return null;
    }
}
