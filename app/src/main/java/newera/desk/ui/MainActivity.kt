package newera.desk.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import newera.desk.BuildConfig
import newera.desk.Link
import newera.desk.Prefs
import newera.desk.ProjectionService
import newera.desk.Profile
import newera.desk.R
import newera.desk.Status
import newera.desk.cluster.MetadataListener
import newera.desk.mirror.TouchRelayService
import newera.desk.shell.ShellLink

/** The phone screen: connection, profile, link type, display settings and access. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var statusView: TextView
    private lateinit var actionButton: Button
    private lateinit var accessView: TextView
    private var unobserve: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        setContentView(build())
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
        autoStart(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        autoStart(intent)
    }

    override fun onResume() {
        super.onResume()
        unobserve = Status.observe(::render)
        renderAccess()
    }

    override fun onPause() {
        unobserve?.invoke()
        super.onPause()
    }

    /** A head unit plugged in over USB starts the desktop profile right away when access is ready. */
    private fun autoStart(intent: Intent?) {
        if (intent?.action != "android.hardware.usb.action.USB_ACCESSORY_ATTACHED") return
        if (Status.current.state == Status.State.IDLE || Status.current.state == Status.State.ERROR) {
            if (prefs.profile == Profile.DESKTOP && ShellLink.access() == ShellLink.Access.GRANTED) startDesktop()
        }
    }

    private fun build(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        column.addView(text(getString(R.string.app_name), 26f, bold = true))
        column.addView(text(getString(R.string.versions, BuildConfig.VERSION_NAME, BuildConfig.CARLIFE_SDK_VERSION), 13f, Color.GRAY))
        statusView = text("", 16f).also { it.setPadding(0, dp(16), 0, dp(8)); column.addView(it) }
        actionButton = Button(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setOnClickListener { toggle() }
        }
        column.addView(actionButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)))

        column.addView(header(R.string.profile))
        column.addView(choices(listOf(R.string.profile_desktop to Profile.DESKTOP, R.string.profile_mirror to Profile.MIRROR),
            prefs.profile) { prefs.profile = it; renderAccess() })
        column.addView(CheckBox(this).apply {
            setText(R.string.desktop_sound)
            isChecked = prefs.desktopSound
            setOnCheckedChangeListener { _, on ->
                prefs.desktopSound = on
                if (on) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            }
        })
        column.addView(header(R.string.link))
        column.addView(choices(listOf(R.string.link_auto to Link.AUTO, R.string.link_usb to Link.USB, R.string.link_wifi to Link.WIFI),
            prefs.link) { prefs.link = it })
        column.addView(header(R.string.dpi))
        column.addView(choices(listOf(120, 128, 160, 200).map { R.string.dpi_value to it }, prefs.dpi,
            label = { _, v -> v.toString() }) { prefs.dpi = it })
        column.addView(header(R.string.bitrate))
        column.addView(choices(listOf(4, 8, 12).map { R.string.bitrate_value to it * 1_000_000 }, prefs.maxBitrate,
            label = { _, v -> getString(R.string.bitrate_value, v / 1_000_000) }) { prefs.maxBitrate = it })

        column.addView(header(R.string.access))
        accessView = text("", 14f).also { column.addView(it) }
        column.addView(button(R.string.grant_shizuku) { ShellLink.requestAccess(REQUEST_SHIZUKU) })
        column.addView(button(R.string.open_accessibility) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        column.addView(button(R.string.grant_cluster) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        column.addView(button(R.string.grant_audio) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO) })
        column.addView(button(R.string.battery) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        return ScrollView(this).apply { addView(column) }
    }

    private fun render(snapshot: Status.Snapshot) {
        val label = when (snapshot.state) {
            Status.State.IDLE -> R.string.status_idle
            Status.State.WAITING -> R.string.status_waiting
            Status.State.CONNECTING -> R.string.status_connecting
            Status.State.PROJECTING -> R.string.status_projecting
            Status.State.PAUSED -> R.string.status_paused
            Status.State.ERROR -> R.string.status_error
        }
        statusView.text = listOf(getString(label), snapshot.detail).filter { it.isNotBlank() }.joinToString(" · ")
        val running = snapshot.state != Status.State.IDLE && snapshot.state != Status.State.ERROR
        actionButton.setText(if (running) R.string.disconnect else R.string.connect)
        actionButton.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (running) 0xFFC62828.toInt() else 0xFF2E7D32.toInt())
        }
    }

    private fun renderAccess() {
        val shizuku = when (ShellLink.access()) {
            ShellLink.Access.GRANTED -> R.string.access_granted
            ShellLink.Access.NOT_GRANTED -> R.string.access_not_granted
            ShellLink.Access.NOT_RUNNING -> R.string.access_not_running
        }
        val power = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        accessView.text = listOf(
            getString(R.string.access_shizuku, getString(shizuku)),
            getString(R.string.access_touch, getString(if (TouchRelayService.enabled) R.string.access_granted else R.string.access_not_granted)),
            getString(R.string.access_cluster, getString(if (MetadataListener.connected) R.string.access_granted else R.string.access_not_granted)),
            getString(R.string.access_battery, getString(if (power) R.string.access_granted else R.string.access_not_granted)),
        ).joinToString("\n")
    }

    private fun toggle() {
        val state = Status.current.state
        if (state != Status.State.IDLE && state != Status.State.ERROR) {
            startService(Intent(this, ProjectionService::class.java).setAction(ProjectionService.ACTION_STOP))
            return
        }
        when (prefs.profile) {
            Profile.DESKTOP -> when {
                ShellLink.access() != ShellLink.Access.GRANTED -> {
                    Status.set(Status.State.ERROR, getString(R.string.status_need_shizuku)); ShellLink.requestAccess(REQUEST_SHIZUKU)
                }
                // Sound needs capture consent; without it the desktop still starts, silent.
                prefs.desktopSound -> askCapture()
                else -> startDesktop()
            }
            Profile.MIRROR -> askCapture()
        }
    }

    @Suppress("DEPRECATION")
    private fun askCapture() =
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), REQUEST_CAPTURE)

    private fun startDesktop() {
        Status.set(Status.State.WAITING)
        startForegroundService(Intent(this, ProjectionService::class.java))
    }

    @Deprecated("platform API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            if (prefs.profile == Profile.DESKTOP) startDesktop()
            return
        }
        Status.set(Status.State.WAITING)
        startForegroundService(Intent(this, ProjectionService::class.java)
            .putExtra(ProjectionService.EXTRA_CODE, resultCode).putExtra(ProjectionService.EXTRA_DATA, data))
    }

    private fun <T> choices(options: List<Pair<Int, T>>, selected: T, label: (Int, T) -> String = { res, _ -> getString(res) },
                            onPick: (T) -> Unit) = RadioGroup(this).apply {
        orientation = RadioGroup.HORIZONTAL
        options.forEach { (res, value) ->
            val button = RadioButton(context).apply { text = label(res, value); id = View.generateViewId() }
            addView(button)
            if (value == selected) check(button.id)
            button.setOnCheckedChangeListener { _, checked -> if (checked) onPick(value) }
        }
    }

    private fun header(res: Int) = text(getString(res), 15f, bold = true).apply { setPadding(0, dp(20), 0, dp(4)) }

    private fun button(res: Int, action: () -> Unit) = Button(this).apply {
        setText(res); isAllCaps = false; setOnClickListener { action() }
    }

    private fun text(value: String, sp: Float, color: Int = Color.BLACK, bold: Boolean = false) = TextView(this).apply {
        text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.START
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun dp(value: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val REQUEST_CAPTURE = 1
        private const val REQUEST_SHIZUKU = 2
        private const val REQUEST_NOTIFICATIONS = 3
        private const val REQUEST_AUDIO = 4
    }
}
