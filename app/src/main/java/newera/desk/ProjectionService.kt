package newera.desk

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import carlife.phone.protocol.DeviceInfo
import carlife.phone.sdk.AutoDiscovery
import carlife.phone.sdk.DiscoveryListener
import carlife.phone.sdk.Endpoint
import carlife.phone.sdk.Event
import carlife.phone.sdk.Listener
import carlife.phone.sdk.Mode
import carlife.phone.sdk.Output
import carlife.phone.sdk.Phase
import carlife.phone.sdk.ProjectionSession
import carlife.phone.sdk.Reason
import carlife.phone.sdk.Routes
import carlife.phone.sdk.ScreenCapture
import carlife.phone.sdk.Touch
import carlife.phone.sdk.WirelessTarget
import carlife.phone.session.SessionConfig
import android.media.AudioManager
import android.view.KeyEvent
import newera.desk.audio.PlaybackPump
import newera.desk.cluster.ClusterFeed
import newera.desk.desktop.DesktopActivity
import newera.desk.input.BackGesture
import newera.desk.input.KeyAction
import newera.desk.input.Keys
import newera.desk.input.Pointer
import newera.desk.input.TouchTranslator
import newera.desk.input.toMotionEvent
import newera.desk.mirror.TouchRelayService
import newera.desk.shell.IShellService
import newera.desk.shell.ShellLink
import newera.desk.video.SurfaceEncoder

/**
 * Owns one projection from start to stop: finds the head unit, runs the SDK session and feeds it.
 *
 * Desktop profile: the shell service hosts a separate display; this service encodes it and relays touches and keys
 * into it. Mirror profile: the SDK's ScreenCapture sends the phone screen; touches go to [TouchRelayService].
 */
class ProjectionService : Service() {
    private lateinit var prefs: Prefs
    private lateinit var profile: Profile
    private val worker = HandlerThread("newera-worker").apply { start() }
    private val work = Handler(worker.looper)
    private var discovery: AutoDiscovery? = null
    @Volatile private var session: ProjectionSession? = null
    @Volatile private var stopping = false
    private var projection: MediaProjection? = null
    private var shell: IShellService? = null
    private var encoder: SurfaceEncoder? = null
    private var sound: PlaybackPump? = null
    private val backGesture = BackGesture { SystemClock.uptimeMillis() }
    private var desktopShown = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val translator = TouchTranslator { SystemClock.uptimeMillis() }
    private val routes by lazy { Routes(SessionConfig(deviceInfo())) }

    private val usbPermission = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { discovery?.refreshUsb() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (session != null || discovery != null) return START_NOT_STICKY
        prefs = Prefs(this)
        profile = prefs.profile
        // Mirror needs the capture consent; the desktop uses it, when given, only for sound.
        val data = intent?.let { @Suppress("DEPRECATION") it.getParcelableExtra<Intent>(EXTRA_DATA) }
        goForeground(withProjection = data != null)
        if (data != null) {
            projection = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(intent.getIntExtra(EXTRA_CODE, 0), data)
        }
        if (profile == Profile.MIRROR && projection == null) { fail("screen capture consent missing"); return START_NOT_STICKY }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "newera:projection").apply { acquire() }
        registerUsbReceiver()
        if (profile == Profile.DESKTOP) work.post {
            shell = ShellLink.connect()
            if (shell == null) fail(getString(R.string.status_need_shizuku)) else startDiscovery()
        } else startDiscovery()
        return START_NOT_STICKY
    }

    private fun startDiscovery() = Handler(mainLooper).post {
        if (stopping) return@post
        Status.set(Status.State.WAITING)
        val link = prefs.link
        discovery?.close()
        discovery = AutoDiscovery(this, object : DiscoveryListener {
            override fun onUsb(accessory: UsbAccessory, permitted: Boolean) {
                if (link == Link.WIFI) return
                val usb = getSystemService(UsbManager::class.java)
                if (permitted) connect(routes.usb(usb, accessory)) else usb.requestPermission(accessory, permissionIntent())
            }
            // The user chose this network for the car; the head unit on it connects to us.
            override fun onWireless(target: WirelessTarget) {
                if (link != Link.USB) connect(routes.wireless(target) { true })
            }
            override fun onUnavailable(mode: Mode) { Log.i(TAG, "unavailable: $mode") }
        }).start(wireless = link != Link.USB)
    }

    @Synchronized private fun connect(endpoint: Endpoint) {
        if (session != null || stopping) return
        Status.set(Status.State.CONNECTING)
        session = when (profile) {
            Profile.DESKTOP -> ProjectionSession(endpoint, desktopListener, retries = RETRIES).start()
            Profile.MIRROR -> ScreenCapture(projection!!, resources.displayMetrics.densityDpi, playback = canRecordAudio())
                .start(endpoint, mirrorListener, retries = RETRIES)
        }
        ClusterFeed.attach(session)
    }

    private fun onPhase(event: Event) {
        Log.i(TAG, "phase ${event.phase} attempt ${event.attempt} ${event.reason ?: ""}")
        when (event.phase) {
            Phase.CONNECTING, Phase.NEGOTIATING -> Status.set(Status.State.CONNECTING)
            Phase.CONNECTED -> { Status.set(Status.State.CONNECTING); ClusterFeed.connected() }
            Phase.PLAYING -> { Status.set(Status.State.PROJECTING); ClusterFeed.connected() }
            Phase.PAUSED, Phase.RETRYING -> {
                Status.set(Status.State.PAUSED, event.reason?.name.orEmpty())
                if (event.phase == Phase.RETRYING) pausePlayer()
                work.post { stopVideo() }
            }
            Phase.CLOSED -> {
                if (event.reason != Reason.CANCELLED) pausePlayer()
                work.post { sessionEnded(event.reason) }
            }
            Phase.IDLE -> Unit
        }
    }

    private fun sessionEnded(reason: Reason?) {
        stopVideo()
        session = null
        ClusterFeed.attach(null)
        if (stopping) return
        when {
            // A mirror capture is single-use: new consent is needed for the next one.
            profile == Profile.MIRROR -> fail(reason?.name.orEmpty())
            reason == Reason.DENIED || reason == Reason.REJECTED -> fail(reason.name)
            // Keep the desktop and its apps; wait for the head unit to come back.
            else -> startDiscovery()
        }
    }

    private val desktopListener = object : Listener {
        override fun onEvent(event: Event) = onPhase(event)
        override fun onStream(output: Output) { work.post { startVideo(output) } }
        override fun onKeyFrameRequest() { encoder?.requestKeyFrame() }
        override fun onTouch(touch: Touch) {
            val fitted = touch.fit(touch.width, touch.height) ?: return
            val frames = synchronized(translator) { translator.translate(fitted.action, fitted.pointers(), fitted.gesture) }
            frames.forEach { frame -> runCatching { shell?.injectMotion(frame.toMotionEvent()) } }
        }
        override fun onKey(code: Int, action: Int?, modifiers: Int) {
            if (action != null && action != 0) return // act once, on key down or on an instantaneous key
            when (val mapped = Keys.map(code)) {
                KeyAction.ShowDesktop -> work.post { showDesktop() }
                // A second Back right after the first goes to the desktop, as the on-screen Home does.
                is KeyAction.Inject -> if (mapped.androidKeyCode == KeyEvent.KEYCODE_BACK && backGesture.press()) {
                    work.post { showDesktop() }
                } else runCatching { shell?.injectKey(mapped.androidKeyCode) }
                null -> Unit
            }
        }
    }

    private val mirrorListener = object : Listener {
        override fun onEvent(event: Event) = onPhase(event)
        override fun onTouch(touch: Touch) {
            val size = android.graphics.Point()
            @Suppress("DEPRECATION")
            getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealSize(size)
            val fitted = touch.fit(size.x, size.y) ?: return
            val frames = synchronized(translator) { translator.translate(fitted.action, fitted.pointers(), fitted.gesture) }
            TouchRelayService.deliver(frames)
        }
        override fun onKey(code: Int, action: Int?, modifiers: Int) {
            if (action != null && action != 0) return
            TouchRelayService.key(code)
        }
    }

    private fun startVideo(output: Output) {
        stopVideo()
        val shell = shell ?: return
        if (!output.active) return
        try {
            val next = SurfaceEncoder(output, prefs.maxBitrate)
            encoder = next
            val f = output.format
            shell.attach(next.surface, f.width, f.height, prefs.dpi)
            if (!desktopShown) desktopShown = showDesktop()
            next.requestKeyFrame()
            sound = projection?.takeIf { canRecordAudio() }?.let { PlaybackPump.start(it, output) }
        } catch (e: Exception) {
            Log.w(TAG, "video start failed", e)
            Status.set(Status.State.ERROR, e.javaClass.simpleName)
        }
    }

    private fun stopVideo() {
        synchronized(translator) { translator.reset() }.forEach { runCatching { shell?.injectMotion(it.toMotionEvent()) } }
        sound?.close()
        sound = null
        runCatching { shell?.detach() }
        encoder?.close()
        encoder = null
    }

    /** The link is gone: stop the music the car can no longer play, as a car stereo would. */
    private fun pausePlayer() {
        val audio = getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }

    private fun showDesktop(): Boolean =
        runCatching { shell?.launch(DesktopActivity.component(this)) == true }.getOrDefault(false)

    private fun fail(detail: String) {
        Status.set(Status.State.ERROR, detail)
        shutdown(keepStatus = true)
    }

    private fun shutdown(keepStatus: Boolean = false) {
        if (stopping) return
        stopping = true
        Handler(mainLooper).post { discovery?.close(); discovery = null }
        work.post {
            session?.close()
            session?.awaitClosed(3000)
            stopVideo()
            runCatching { shell?.release() }
            desktopShown = false
            projection?.stop()
            if (!keepStatus) Status.set(Status.State.IDLE)
            Handler(mainLooper).post { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbPermission) }
        wakeLock?.takeIf { it.isHeld }?.release()
        worker.quitSafely()
        super.onDestroy()
    }

    private fun goForeground(withProjection: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, ProjectionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.disconnect), stop).build())
            .build()
        val type = when {
            profile == Profile.MIRROR -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            withProjection -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        startForeground(NOTIFICATION_ID, note, type)
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbPermission, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(usbPermission, filter)
    }

    private fun permissionIntent() = PendingIntent.getBroadcast(this, 0,
        Intent(ACTION_USB_PERMISSION).setPackage(packageName), PendingIntent.FLAG_MUTABLE)

    private fun canRecordAudio() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun deviceInfo() = DeviceInfo(
        board = Build.BOARD, brand = Build.BRAND, device = Build.DEVICE, hardware = Build.HARDWARE,
        manufacturer = Build.MANUFACTURER, model = Build.MODEL, product = Build.PRODUCT,
        release = Build.VERSION.RELEASE, sdk = Build.VERSION.SDK_INT.toString(), sdkInt = Build.VERSION.SDK_INT,
    )

    companion object {
        private const val TAG = "NewEraService"
        private const val CHANNEL = "projection"
        private const val NOTIFICATION_ID = 1
        private const val RETRIES = 8
        const val ACTION_STOP = "newera.desk.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val ACTION_USB_PERMISSION = "newera.desk.USB_PERMISSION"
    }
}

private fun Touch.pointers() = points.map { Pointer(it.id, it.x.toFloat(), it.y.toFloat()) }
