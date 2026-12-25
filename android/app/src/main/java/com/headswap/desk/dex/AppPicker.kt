package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors

/** One way to choose an installed app: its icon, its name and a search line. */
internal object AppPicker {
    class App(val key: String, val label: String, val icon: () -> Drawable?)

    /** [none] offers a first line that means no app. */
    fun show(activity: Activity, ui: DesktopSetupViews, title: String, apps: List<App>, none: String? = null, pick: (App?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val loader = Executors.newSingleThreadExecutor()
        val icons = LruCache<String, Drawable>(128)
        val content = ui.column()
        val search = EditText(activity).apply {
            hint = "Search"; setSingleLine(true); minHeight = ui.dp(48)
            setTextColor(NewEraPalette.textPrimary); setHintTextColor(NewEraPalette.textSecondary)
        }
        content.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(20), 0, ui.dp(20), 0) })
        var shown: List<App?> = emptyList()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, reused: View?, parent: ViewGroup?): View {
                val row = reused as? LinearLayout ?: LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ui.dp(60)
                    setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(8))
                    addView(ImageView(activity), LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { marginEnd = ui.dp(16) })
                    addView(TextView(activity).apply { textSize = 16f; setTextColor(NewEraPalette.textPrimary) }, LinearLayout.LayoutParams(0, -2, 1f))
                }
                val icon = row.getChildAt(0) as ImageView
                val app = shown[position]
                (row.getChildAt(1) as TextView).text = app?.label ?: none
                icon.tag = app?.key
                icon.setImageDrawable(app?.let { icons.get(it.key) })
                if (app != null && icons.get(app.key) == null && !loader.isShutdown) loader.execute {
                    val image = runCatching(app.icon).getOrNull() ?: return@execute
                    main.post { icons.put(app.key, image); if (icon.tag == app.key) icon.setImageDrawable(image) }
                }
                return row
            }
        }
        val list = ListView(activity).apply { divider = null; this.adapter = adapter }
        content.addView(list, LinearLayout.LayoutParams(-1, ui.dp(340)))
        val empty = ui.text(content, "No apps found", 15f).apply { gravity = Gravity.CENTER }
        fun filter(query: String) {
            val found = apps.filter { it.label.contains(query, true) }
            shown = if (none != null && query.isEmpty()) listOf<App?>(null) + found else found
            adapter.notifyDataSetChanged()
            list.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
            empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        }
        filter("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(text: Editable?) = filter(text?.toString()?.trim().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        val dialog = AlertDialog.Builder(activity).setTitle(title).setView(content).setNegativeButton("Cancel", null).create()
        dialog.setOnDismissListener { loader.shutdownNow() }
        list.setOnItemClickListener { _, _, position, _ -> val app = shown[position]; dialog.dismiss(); pick(app) }
        dialog.show()
    }
}
