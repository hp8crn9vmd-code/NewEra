package com.headswap.desk.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.headswap.desk.AppLog
import com.headswap.desk.R

/**
 * Third-party apps that Android Auto shows on a "developer HU" (Headswap presents itself as Desktop Head Unit, AA has
 * "Unknown sources" on). Installed ones are found automatically (HuApps.detect), the catalog is only recommendations
 * with a link to the releases. Nothing is downloaded or installed by us. A catalog package must also be in the manifest
 * `<queries>`, otherwise it is not visible on API 30+ (the `<intent>` there finds the rest).
 */
class HuApp(
    val name: String,
    val pkg: String,
    val url: String,
    val descRes: Int,
    /** The requirement line ("Needs Android 15+") or null. */
    val reqRes: Int? = null,
    /** The phone's minimum SDK_INT; 0 - no restriction. */
    val minSdk: Int = 0,
)

/** What to show about an app: whether it is installed and whether it will run on this phone. */
data class HuAppStatus(val installed: Boolean, val unsupported: Boolean)

/**
 * A candidate from the PackageManager queries: the package, whether it is a system one and who installed it (null -
 * adb, a browser, the package installer).
 */
data class AppCandidate(val pkg: String, val isSystem: Boolean, val installer: String?)

/**
 * The selection result: packages for "Installed on the phone" (in order of discovery) and catalog entries for
 * "Recommended".
 */
class AppsSelection(val installed: List<String>, val recommended: List<HuApp>)

object HuApps {
    /** Android Auto shows apps from Play anyway, so they are not listed. */
    const val PLAY_INSTALLER = "com.android.vending"

    private const val CATEGORY_PROJECTION = "com.google.android.gms.car.category.CATEGORY_PROJECTION"
    private const val CATEGORY_CAR_LAUNCHER = "android.intent.category.CAR_LAUNCHER"

    val CATALOG: List<HuApp> = listOf(
        HuApp(
            "Fermata Auto", "me.aap.fermata.auto.dear.google.why",
            "https://github.com/AndreyPavlenko/Fermata/releases", R.string.apps_fermata_desc,
        ),
        HuApp(
            "ParkedTube", "dev.codex.aaparkedyoutube",
            "https://github.com/gadmin2151/ParkedTube/releases", R.string.apps_parkedtube_desc,
            R.string.apps_aabrowser_req, minSdk = 35,
        ),
        HuApp(
            "AABrowser", "com.kododake.aabrowser",
            "https://github.com/kododake/AABrowser/releases", R.string.apps_aabrowser_desc,
            R.string.apps_aabrowser_req, minSdk = 35,
        ),
    )

    /** Pure status logic: the installation check and SDK_INT come from outside (fakes in tests). */
    fun status(app: HuApp, isInstalled: (String) -> Boolean, sdkInt: Int): HuAppStatus =
        HuAppStatus(isInstalled(app.pkg), sdkInt < app.minSdk)

    /**
     * Pure selection logic, without Android. "Installed" gets a candidate that is not ourselves, not a system app and
     * not from Play, plus everything from the catalog that is on the phone (even if the queries did not find it).
     * "Recommended" gets the catalog apps that are missing.
     */
    fun select(
        candidates: List<AppCandidate>,
        selfPkg: String,
        catalog: List<HuApp>,
        isInstalled: (String) -> Boolean,
    ): AppsSelection {
        val installed = LinkedHashSet<String>()
        for (c in candidates) {
            if (c.pkg == selfPkg || c.isSystem || c.installer == PLAY_INSTALLER) continue
            installed.add(c.pkg)
        }
        for (app in catalog) if (isInstalled(app.pkg)) installed.add(app.pkg)
        return AppsSelection(installed.toList(), catalog.filter { it.pkg !in installed })
    }

    /**
     * Looks for AA apps on the phone: player services (CATEGORY_PROJECTION) and full-screen activities (CAR_LAUNCHER).
     */
    fun detect(ctx: Context): AppsSelection =
        select(scan(ctx.packageManager), ctx.packageName, CATALOG) { isInstalled(ctx, it) }

    private fun scan(pm: PackageManager): List<AppCandidate> {
        val projection = Intent(Intent.ACTION_MAIN).addCategory(CATEGORY_PROJECTION)
        val carLauncher = Intent(Intent.ACTION_MAIN).addCategory(CATEGORY_CAR_LAUNCHER)
        val infos = ArrayList<ApplicationInfo>()
        try {
            val services = if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentServices(projection, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") pm.queryIntentServices(projection, 0)
            }
            services.mapNotNullTo(infos) { it.serviceInfo?.applicationInfo }
            val activities = if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(carLauncher, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") pm.queryIntentActivities(carLauncher, 0)
            }
            activities.mapNotNullTo(infos) { it.activityInfo?.applicationInfo }
        } catch (e: Exception) {
            AppLog.e("The search for AA apps failed: ${e.message}")
        }
        return infos.distinctBy { it.packageName }.map {
            val system = it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            AppCandidate(it.packageName, system, installerOf(pm, it.packageName))
        }
    }

    private fun installerOf(pm: PackageManager, pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        }
    } catch (_: Exception) {
        null
    }

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun status(ctx: Context, app: HuApp): HuAppStatus = status(app, { isInstalled(ctx, it) }, Build.VERSION.SDK_INT)

    /** The launch Intent or null: an app may have no icon of its own (then the "Open" button is not shown). */
    fun launchIntent(ctx: Context, pkg: String): Intent? =
        ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun download(ctx: Context, app: HuApp) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            AppLog.e("${app.name}: the browser did not open: ${e.message}")
        }
    }

    fun open(ctx: Context, pkg: String) {
        try {
            launchIntent(ctx, pkg)?.let { ctx.startActivity(it) }
        } catch (e: Exception) {
            AppLog.e("$pkg: did not start: ${e.message}")
        }
    }
}
