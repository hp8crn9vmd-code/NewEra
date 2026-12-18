package newera.desk.desktop

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

data class AppEntry(val component: ComponentName, val label: String, val icon: Drawable)

/** The phone's launchable apps, except this one. */
object AppCatalog {
    fun load(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(main, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                AppEntry(ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    it.loadLabel(pm).toString(), it.loadIcon(pm))
            }
            .sortedBy { it.label.lowercase() }
    }
}
