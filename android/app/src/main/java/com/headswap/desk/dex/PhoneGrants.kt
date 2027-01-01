package com.headswap.desk.dex

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import com.flyfishxu.kadb.Kadb
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.cluster.ClusterNavigationListener
import java.util.concurrent.atomic.AtomicReference

/**
 * What the user can allow in one go after reading the list. Every command is fixed, names this package only and carries
 * nothing that came from outside. Android's own pages for the same things stay reachable one by one.
 */
internal object PhoneGrantPolicy {
    enum class Grant(val title: String, val reason: String) {
        STAY_ACTIVATED("Automatic activation", "After a restart or an update, NewEra turns on Wireless debugging and activates itself. Paired devices no longer expire after 7 days"),
        NOTIFICATION_ACCESS("Notification access", "Navigation prompts on the instrument cluster and HUD"),
        OVERLAY("Display over other apps", "Darkens the phone over any app while the car shows NewEra"),
        BATTERY("Unrestricted battery", "Keeps the connection alive in the background"),
        NEARBY("Bluetooth and nearby devices", "Connects to a wireless head unit"),
        CALLS("Phone calls", "Shows a call on the car screen, answers, mutes, holds and ends it, and calls the number you choose there"),
        PHONE_LISTS("Contacts and recent calls", "Shows names, favorites and recent calls on the car screen. They stay on this phone"),
        NOTIFICATIONS("Notifications", "Shows how far an activation is, and the connection to the car"),
        MICROPHONE("Microphone", "Voice search on the car screen. NewEra listens only after you tap the microphone"),
        LOCAL_NETWORK("Local network", "Finds the phone and the head unit on the local network"),
        INSTALL("Install updates", "Installs verified updates of NewEra"),
        USB_DEBUGGING("USB debugging", "Activates from a computer and restores the car screen over the cable. Each computer still has to be allowed on the phone"),
    }

    private const val PREFIX = "android.permission."
    val nearby = listOf("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "NEARBY_WIFI_DEVICES").map(PREFIX::plus)
    val calls = listOf("READ_PHONE_STATE", "CALL_PHONE", "ANSWER_PHONE_CALLS").map(PREFIX::plus)
    val phoneLists = listOf("READ_CONTACTS", "READ_CALL_LOG", "WRITE_CALL_LOG").map(PREFIX::plus)
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val MICROPHONE = "android.permission.RECORD_AUDIO"
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    fun offered(sdk: Int): List<Grant> = Grant.entries.filter { it != Grant.LOCAL_NETWORK || sdk >= 37 }

    fun commands(grant: Grant, uid: Int): List<String> {
        require(uid >= 10000 && uid % 100000 >= 10000) { "Invalid application UID" }
        val user = uid / 100000
        val app = ManualAccessPolicy.PACKAGE
        fun permission(name: String) = "pm grant --user $user $app $name"
        fun operation(name: String) = "cmd appops set --user $user $app $name allow"
        // Android holds these back for an app that was installed from a file, until its own switch is on.
        val restricted = operation("ACCESS_RESTRICTED_SETTINGS")
        return when (grant) {
            Grant.STAY_ACTIVATED -> listOf(permission(WirelessDebugging.PERMISSION))
            Grant.NOTIFICATION_ACCESS -> listOf(restricted,
                "cmd notification allow_listener $app/com.headswap.desk.cluster.ClusterNavigationListener $user")
            Grant.OVERLAY -> listOf(restricted, operation("SYSTEM_ALERT_WINDOW"))
            Grant.BATTERY -> listOf("cmd deviceidle whitelist +$app")
            Grant.NEARBY -> nearby.map(::permission)
            // The operation lets CarCallService mute, hold and dial during a call. NewEra does not become the phone app for it.
            Grant.CALLS -> calls.map(::permission) + operation("MANAGE_ONGOING_CALLS")
            Grant.PHONE_LISTS -> listOf(restricted) + phoneLists.map(::permission)
            Grant.NOTIFICATIONS -> listOf(permission(NOTIFICATIONS))
            Grant.MICROPHONE -> listOf(permission(MICROPHONE))
            Grant.LOCAL_NETWORK -> listOf(permission(LOCAL_NETWORK))
            Grant.INSTALL -> listOf(operation("REQUEST_INSTALL_PACKAGES"))
            Grant.USB_DEBUGGING -> listOf(DesktopUsbDebuggingPolicy.TURN_ON)
        }
    }

    /**
     * What is given on the connection that activates NewEra anyway. Staying activated belongs to every activation. The rest
     * was agreed to before it. The switch for USB debugging is left out: some phones end the connection with it.
     */
    fun withActivation(missing: List<Grant>, agreed: Set<String>): List<Grant> =
        missing.filter { it == Grant.STAY_ACTIVATED || it != Grant.USB_DEBUGGING && it.name in agreed }

    /** What the person has agreed to before the first activation and what is still missing after it. */
    fun agreed(missing: List<Grant>, names: Set<String>): List<Grant> = missing.filter { it.name in names }

    /** Asking on its own is only worth it for what this phone needs. In the list everything is offered. */
    fun worthAsking(missing: List<Grant>, usbDebuggingRequired: Boolean): Boolean =
        missing.any { it != Grant.USB_DEBUGGING || usbDebuggingRequired }
}

/** Runs [PhoneGrantPolicy] over the paired debugging connection, and believes only what Android says afterwards. */
internal object PhoneGrants {
    @Volatile var running = false
        private set

    fun granted(context: Context, grant: PhoneGrantPolicy.Grant): Boolean = runCatching {
        fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        when (grant) {
            PhoneGrantPolicy.Grant.STAY_ACTIVATED -> WirelessDebugging.permitted(context)
            PhoneGrantPolicy.Grant.NOTIFICATION_ACCESS -> context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, ClusterNavigationListener::class.java))
            PhoneGrantPolicy.Grant.OVERLAY -> Settings.canDrawOverlays(context)
            PhoneGrantPolicy.Grant.BATTERY -> DesktopOnboardingActivity.batteryExempt(context)
            PhoneGrantPolicy.Grant.NEARBY -> PhoneGrantPolicy.nearby.all(::has)
            PhoneGrantPolicy.Grant.CALLS -> PhoneGrantPolicy.calls.all(::has)
            PhoneGrantPolicy.Grant.PHONE_LISTS -> PhoneGrantPolicy.phoneLists.all(::has)
            PhoneGrantPolicy.Grant.NOTIFICATIONS -> has(PhoneGrantPolicy.NOTIFICATIONS)
            PhoneGrantPolicy.Grant.MICROPHONE -> has(PhoneGrantPolicy.MICROPHONE)
            PhoneGrantPolicy.Grant.LOCAL_NETWORK -> has(Manifest.permission.ACCESS_LOCAL_NETWORK)
            PhoneGrantPolicy.Grant.INSTALL -> context.packageManager.canRequestPackageInstalls()
            // The switch sets up the USB port anew, so it is left alone during a connection, and where the phone does not say.
            PhoneGrantPolicy.Grant.USB_DEBUGGING -> DesktopUsbDebugging.state(context) != DesktopUsbDebuggingPolicy.State.DISABLED ||
                BridgeService.alive || DexState.running
        }
    }.getOrDefault(false)

    fun missing(context: Context): List<PhoneGrantPolicy.Grant> =
        PhoneGrantPolicy.offered(Build.VERSION.SDK_INT).filterNot { granted(context, it) }

    /** Worker thread only. Returns what Android still refuses; throws when the phone cannot be reached. */
    fun allow(context: Context, wanted: List<PhoneGrantPolicy.Grant>): List<PhoneGrantPolicy.Grant> {
        check(Looper.myLooper() != Looper.getMainLooper())
        synchronized(this) { check(!running) { "Already running" }; running = true }
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val found = AtomicReference<DexEndpoint?>()
        val finished = java.util.concurrent.atomic.AtomicBoolean()
        val discovery = AtomicReference<DexDiscovery?>()
        try {
            WirelessDebugging.turnOnAndWait(app, 8_000) { }
            PhoneAdbEndpointRequest(app) { }.use { request ->
                val scanAfter = SystemClock.elapsedRealtime() + 2_000
                var scanned = false
                val connection = request.resolve(discovered = found::get, scanFallback = {
                    if (scanned || SystemClock.elapsedRealtime() < scanAfter) null else {
                        scanned = true
                        AdbLoopbackPortScan.find { !finished.get() && found.get() == null }
                    }
                }, startDiscovery = {
                    main.post {
                        if (!finished.get()) discovery.set(DexDiscovery(app) { _, connect, _ -> found.set(connect) }.also { it.start() })
                    }
                }) { false } ?: throw DesktopPreparationException("Turn on Wi-Fi and Wireless debugging.", canPair = true)
                connection.use {
                    val adb = it.adb
                    IndependentRecoveryAccess.requireThisPhone(app, adb, it.endpoint)
                    wanted.filter { it != PhoneGrantPolicy.Grant.USB_DEBUGGING }.forEach { apply(it, adb) }
                    // Last: some phones restart their debugging with it, and this connection ends.
                    if (PhoneGrantPolicy.Grant.USB_DEBUGGING in wanted) runCatching { apply(PhoneGrantPolicy.Grant.USB_DEBUGGING, adb) }
                        .onFailure { AppLog.i("PHONE grant USB_DEBUGGING: connection ended ${it.javaClass.simpleName}", false) }
                }
            }
            // Android tells other processes about a change a moment later.
            val deadline = System.nanoTime() + 3_000_000_000L
            WirelessDebugging.stayActivated(app)
            while (wanted.any { !granted(app, it) } && System.nanoTime() < deadline) Thread.sleep(150)
            return wanted.filterNot { granted(app, it) }
        } finally {
            finished.set(true)
            main.post { discovery.getAndSet(null)?.close() }
            running = false
        }
    }

    /** [adb] is proved to lead to this phone. An activation never fails because of this: what is missing is offered afterwards. */
    fun withActivation(context: Context, adb: Kadb, checkActive: () -> Unit) {
        // Calls were allowed on Android's own page, or by a version that could only answer and end them.
        val callsInPart = granted(context, PhoneGrantPolicy.Grant.CALLS) && !com.headswap.desk.phone.CarCallService.allowed(context)
        val wanted = PhoneGrantPolicy.withActivation(missing(context), DexPrefs(context).agreedGrants) +
            listOfNotNull(PhoneGrantPolicy.Grant.CALLS.takeIf { callsInPart })
        val until = SystemClock.elapsedRealtime() + WITH_ACTIVATION_MS
        for (grant in wanted) {
            checkActive()
            if (SystemClock.elapsedRealtime() > until) return
            try { apply(grant, adb) } catch (error: InterruptedException) { throw error } catch (error: Exception) {
                AppLog.i("PHONE grant ${grant.name} during the activation: ${error.javaClass.simpleName}", false)
                return
            }
        }
    }
    private const val WITH_ACTIVATION_MS = 6_000L

    private fun apply(grant: PhoneGrantPolicy.Grant, adb: Kadb) {
        for (command in PhoneGrantPolicy.commands(grant, Process.myUid())) {
            val result = adb.shell(command)
            if (result.exitCode != 0) AppLog.i("PHONE grant ${grant.name}: exit=${result.exitCode}", false)
        }
    }
}
