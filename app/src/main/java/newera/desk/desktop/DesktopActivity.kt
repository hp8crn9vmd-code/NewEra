package newera.desk.desktop

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import newera.desk.Prefs
import newera.desk.R
import newera.desk.shell.ShellLink
import kotlin.concurrent.thread

/**
 * The desktop on the head unit: a sidebar of pinned apps with Back and Home, and the list of all apps.
 * Long-press an app in the list to pin it; long-press a pinned app to unpin it. Apps open on this display.
 */
class DesktopActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var pinnedColumn: LinearLayout
    private var apps: List<AppEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        apps = AppCatalog.load(this)
        setContentView(layout())
        renderPinned()
    }

    override fun onResume() {
        super.onResume()
        val fresh = AppCatalog.load(this)
        if (fresh.map { it.component } != apps.map { it.component }) { apps = fresh; setContentView(layout()); renderPinned() }
    }

    // The desktop is the root of its display: Back must not finish it.
    @Deprecated("platform API")
    override fun onBackPressed() = Unit

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        if (keyCode == KeyEvent.KEYCODE_BACK) true else super.onKeyDown(keyCode, event)

    private fun layout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BACKGROUND)
        }
        root.addView(sidebar(), LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(96)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(12)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            clipToPadding = false
            adapter = Adapter()
            setOnItemClickListener { _, _, position, _ -> open(apps[position].component) }
            setOnItemLongClickListener { _, _, position, _ -> pin(apps[position]); true }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        return root
    }

    private fun sidebar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(SIDEBAR)
            setPadding(0, dp(8), 0, dp(8))
        }
        bar.addView(TextClock(this).apply {
            format24Hour = "HH:mm"; format12Hour = "h:mm"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); gravity = Gravity.CENTER
        })
        pinnedColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        bar.addView(ScrollView(this).apply { addView(pinnedColumn) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bar.addView(navButton(getString(R.string.back)) { key(KeyEvent.KEYCODE_BACK) })
        bar.addView(navButton(getString(R.string.home)) { goHome() })
        return bar
    }

    private fun renderPinned() {
        pinnedColumn.removeAllViews()
        val byComponent = apps.associateBy { it.component.flattenToString() }
        prefs.pinned.mapNotNull { byComponent[it] }.forEach { entry ->
            pinnedColumn.addView(ImageView(this).apply {
                setImageDrawable(entry.icon)
                contentDescription = entry.label
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setOnClickListener { open(entry.component) }
                setOnLongClickListener { unpin(entry); true }
            }, LinearLayout.LayoutParams(dp(68), dp(68)))
        }
    }

    private fun pin(entry: AppEntry) {
        prefs.pinned = prefs.pinned + entry.component.flattenToString()
        renderPinned()
        Toast.makeText(this, getString(R.string.pinned, entry.label), Toast.LENGTH_SHORT).show()
    }

    private fun unpin(entry: AppEntry) {
        prefs.pinned = prefs.pinned - entry.component.flattenToString()
        renderPinned()
        Toast.makeText(this, getString(R.string.unpinned, entry.label), Toast.LENGTH_SHORT).show()
    }

    /** Opens an app on this display: through the shell when available, else with a launch-display option. */
    private fun open(component: ComponentName) = thread(isDaemon = true) {
        val viaShell = runCatching { ShellLink.service?.launch(component.flattenToString()) == true }.getOrDefault(false)
        if (!viaShell) runOnUiThread {
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(display?.displayId ?: 0)
            runCatching {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options.toBundle())
            }.onFailure { Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show() }
        }
    }

    private fun key(code: Int) = thread(isDaemon = true) { runCatching { ShellLink.service?.injectKey(code) } }

    private fun goHome() = thread(isDaemon = true) { runCatching { ShellLink.service?.launch(component(this)) } }

    private fun navButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(0, dp(14), 0, dp(14))
        isFocusable = true
        setOnClickListener { action() }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: LinearLayout(this@DesktopActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context), LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(TextView(context).apply {
                    setTextColor(Color.WHITE); maxLines = 1; gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val entry = apps[position]
            (cell.getChildAt(0) as ImageView).setImageDrawable(entry.icon)
            (cell.getChildAt(1) as TextView).text = entry.label
            return cell
        }
    }

    private fun dp(value: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(),
        resources.displayMetrics).toInt()

    companion object {
        private const val BACKGROUND = 0xFF101418.toInt()
        private const val SIDEBAR = 0xFF1C232B.toInt()
        fun component(context: Context) = ComponentName(context, DesktopActivity::class.java).flattenToString()
    }
}
