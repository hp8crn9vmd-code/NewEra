package com.newera.launcher.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.telecom.TelecomManager;

import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.ui.HomePage;

import java.util.List;

/**
 * Starts with the map and phone apps that Android already uses, so the first drive needs no setup, and on a phone that
 * never had the launcher with a few more that are useful on the road. A choice of the user, an empty card included, is
 * never changed.
 */
public final class FirstChoices {
    private FirstChoices() {}

    /** One app for each purpose, the first that is installed: music, messages, another map, video, the web. */
    private static final String[][] USEFUL = {
            {"com.spotify.music", "com.google.android.apps.youtube.music", "com.anghami", "com.apple.android.music",
                    "deezer.android.app", "com.soundcloud.android", "com.amazon.mp3", "com.sec.android.app.music", "com.miui.player"},
            {"com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.samsung.android.messaging"},
            {"com.waze", "com.google.android.apps.maps", "ru.yandex.yandexnavi", "com.here.app.maps"},
            {"com.google.android.youtube"},
            {"com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox"},
    };

    public static void apply(Context context, Prefs prefs, List<AppEntry> apps) {
        if (!prefs.navigationChosen()) {
            ComponentName map = inCatalog(apps, defaultMap(context.getPackageManager()));
            if (map != null) prefs.setCard(HomePage.MAP, map.flattenToString());
        }
        if (!prefs.phoneChosen()) {
            TelecomManager telecom = context.getSystemService(TelecomManager.class);
            ComponentName phone = inCatalog(apps, telecom == null ? null : telecom.getDefaultDialerPackage());
            if (phone != null) prefs.setCard(HomePage.PHONE, phone.flattenToString());
        }
        if (!apps.isEmpty() && prefs.takeFirstChoice()) {
            int card = HomePage.FIRST_FREE;
            for (String[] purpose : USEFUL) for (String app : purpose) {
                ComponentName found = inCatalog(apps, app);
                if (found == null || found.equals(prefs.navigationApp())) continue;
                prefs.setCard(card++, found.flattenToString());
                break;
            }
        }
        prefs.closeGaps();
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
