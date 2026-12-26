package com.newera.launcher.apps;

import static org.junit.Assert.assertEquals;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
public final class AppCatalogTest {
    private static final String APP = "org.example.chat";
    private final Context context = RuntimeEnvironment.getApplication();
    private final PackageManager pm = context.getPackageManager();

    /** One app with an icon switched on in the manifest and one switched off there, as apps with a choice of icons have. */
    private void install() throws Exception {
        ShadowPackageManager shadow = Shadows.shadowOf(pm);
        PackageInfo info = new PackageInfo();
        info.packageName = APP;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = APP;
        info.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED;
        info.applicationInfo.enabled = true;
        shadow.installPackage(info);
        IntentFilter launcher = new IntentFilter(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        for (ActivityInfo activity : List.of(activity(info, ".Blue", true), activity(info, ".Dark", false))) {
            shadow.addOrUpdateActivity(activity);
            shadow.addIntentFilterForActivity(new ComponentName(APP, activity.name), launcher);
        }
    }

    private static ActivityInfo activity(PackageInfo app, String name, boolean enabled) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = APP;
        info.name = APP + name;
        info.nonLocalizedLabel = "Chat";
        info.applicationInfo = app.applicationInfo;
        info.exported = true;
        info.enabled = enabled;
        return info;
    }

    private List<String> listed() {
        return AppCatalog.load(context).stream().map(entry -> entry.component.getShortClassName()).collect(Collectors.toList());
    }

    @Test public void theIconChosenInTheAppIsListed() throws Exception {
        install();
        assertEquals(List.of(".Blue"), listed());
        pm.setComponentEnabledSetting(new ComponentName(APP, APP + ".Dark"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(new ComponentName(APP, APP + ".Blue"),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        assertEquals(List.of(".Dark"), listed());
    }
}
