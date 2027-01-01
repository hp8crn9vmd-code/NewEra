package com.headswap.desk.desktop

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.Display
import com.headswap.desk.dex.FrontTask

/**
 * The empty page below the apps in a window of the car screen. Back on the first page of an app moves the app behind
 * whatever lies below it. Android 13 leaves the app in front if nothing does, and Back looks broken: with this page
 * below, the app goes, and NewEra sees that it went. Later versions take the app away by themselves.
 */
class PaneGroundActivity : Activity() {
    override fun onStart() { super.onStart(); onlyInTheCar() }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); onlyInTheCar() }

    /** The pages of a display that ends move to the phone's own screen. This one has nothing to show there. */
    private fun onlyInTheCar() { if ((display?.displayId ?: Display.DEFAULT_DISPLAY) == Display.DEFAULT_DISPLAY) finishAndRemoveTask() }

    companion object {
        internal val NEEDED = Build.VERSION.SDK_INT < 34
        internal fun isIt(context: Context, front: FrontTask): Boolean =
            front.owner == context.packageName && front.page?.contains(PaneGroundActivity::class.java.simpleName) == true
    }
}
