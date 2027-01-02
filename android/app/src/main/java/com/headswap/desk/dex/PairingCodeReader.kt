package com.headswap.desk.dex

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.headswap.desk.AppLog

/** NewEra reads the pairing code itself. The person agrees to that once, before the first activation. */
internal object AutomaticPairing {
    /** Android or the person kept the reader off, so this one activation is led through by notifications. */
    @Volatile var byHand = false

    /** Agreed to, and not kept off this time. */
    fun reads(context: Context): Boolean = DexPrefs(context).readerAgreed && !byHand

    private fun component(context: Context) = ComponentName(context, PairingCodeReader::class.java)

    fun enabled(context: Context): Boolean = PairingCodeReader.current != null || runCatching {
        context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { ComponentName.unflattenFromString(it.id.orEmpty()) == component(context) }
    }.getOrDefault(false)

    /** After the first activation NewEra holds the permission for Android's switch, and nobody has to look for it again. */
    fun ready(context: Context): Boolean = reads(context) && (enabled(context) || turnOn(context))

    /** Agreed to, and nobody has to look for Android's switch when a code is needed. */
    fun standsBy(context: Context): Boolean = DexPrefs(context).readerAgreed && (WirelessDebugging.permitted(context) || enabled(context))

    /** The person wants it, from the list of permissions. Once NewEra may turn it on itself, Android's page is not needed for that. */
    fun allow(activity: Activity) {
        byHand = false
        val prefs = DexPrefs(activity)
        if (WirelessDebugging.permitted(activity)) {
            prefs.readerAgreed = true
            Toast.makeText(activity, "NewEra turns it on by itself when a code is needed", Toast.LENGTH_SHORT).show()
        } else RestrictedSettings.request(activity, RestrictedSettings.Access.PAIRING) { _, on -> if (on) prefs.readerAgreed = true }
    }

    /** The reader is at work, so nobody needs to be told what to tap. */
    fun reading(context: Context): Boolean = PairingCodeReader.current != null && !PairingCodeReader.helpless && reads(context)

    private fun turnOn(context: Context): Boolean = WirelessDebugging.permitted(context) && write(context) {
        AccessibilityServiceList.with(it, component(context).flattenToString())
    }.also { AppLog.i("PHONE pairing reader switched on by NewEra: $it", false) }

    /** Nothing is left to read. An accessibility service that stays on would only make other apps suspicious. */
    fun finished(context: Context) {
        val service = PairingCodeReader.current
        if (service != null) runCatching { service.disableSelf() }.onFailure { AppLog.e("PHONE pairing reader", it) }
        else if (WirelessDebugging.permitted(context) && enabled(context))
            write(context) { AccessibilityServiceList.without(it, component(context).flattenToString()) }
    }

    /** The list also holds the services of other apps. If it can't be read, it is not written. */
    private fun write(context: Context, change: (String?) -> String): Boolean = runCatching {
        val resolver = context.contentResolver
        val before = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val after = change(before)
        if (after == before.orEmpty()) return@runCatching true
        Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, after) &&
            (after.isEmpty() || Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1))
    }.onFailure { AppLog.i("PHONE pairing reader: Android kept its list (${it.javaClass.simpleName})", false) }.getOrDefault(false)

    /** Set while About phone is open for the seven taps on the build number. */
    @Volatile var tapsBuildNumber = false
        set(value) { field = value; if (value) PairingCodeReader.beginBuildNumber() }

    /** The page of NewEra that sent the person to Android's Accessibility page, and to which the service leads back. */
    @Volatile var returnTo: Class<out Activity>? = null

    fun need(): PairingPage.Need = if (tapsBuildNumber) PairingPage.Need.BUILD_NUMBER else PhonePairingService.readerNeed()
}

/** Android keeps the enabled services in one text, separated by colons, in the long or the short form of their names. */
internal object AccessibilityServiceList {
    private fun entries(list: String?) = list.orEmpty().split(':').filter { it.isNotBlank() }
    private fun long(name: String): String {
        val (app, type) = name.split('/', limit = 2).takeIf { it.size == 2 } ?: return name
        return if (type.startsWith(".")) "$app/$app$type" else name
    }
    fun with(list: String?, name: String): String =
        if (entries(list).any { long(it) == long(name) }) list.orEmpty() else (entries(list) + name).joinToString(":")
    fun without(list: String?, name: String): String = entries(list).filterNot { long(it) == long(name) }.joinToString(":")
}

/**
 * Goes through Android's pages of the wireless debugging instead of the person: the switch, the window with the code, the
 * code. It looks at the settings app only, and only while an activation waits there. The code stays in memory and is never
 * logged. Android's own questions, about the network and for the screen lock, are left to the person.
 */
class PairingCodeReader : AccessibilityService() {
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private var settingsApp = SETTINGS
    private var labels: Pair<String, PageLabels>? = null
    @Volatile private var scheduled = false
    private var buildNumberSince = 0L
    private var told = false

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        thread = HandlerThread("newera-pairing-reader").apply { start() }
        worker = Handler(thread.looper)
    }

    override fun onServiceConnected() {
        settingsApp = settingsPackage()
        if (settingsApp != SETTINGS) serviceInfo?.let { info -> info.packageNames = arrayOf(settingsApp); serviceInfo = info }
        current = this
        AppLog.i("PHONE pairing reader connected: need=${AutomaticPairing.need()}", false)
        val page = AutomaticPairing.returnTo
        AutomaticPairing.returnTo = null
        if (page != null) worker.postDelayed({ comeBack(page) }, 400)
        else if (AutomaticPairing.need() == PairingPage.Need.NOTHING && DelegatedDesktopAccess.isReady(this)) {
            disableSelf()
            return
        }
        look(0)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { look(LOOK_SOON_MS) }
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (current === this) current = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (current === this) current = null
        thread.quitSafely()
        super.onDestroy()
    }

    /** Several events in a row are one look. Without a need nothing is looked at, and nothing runs on. */
    private fun look(delayMs: Long) {
        if (scheduled || AutomaticPairing.need() == PairingPage.Need.NOTHING) return
        scheduled = true
        if (!worker.postDelayed({ scheduled = false; lookNow() }, delayMs)) scheduled = false
    }

    private fun lookNow() {
        val need = AutomaticPairing.need()
        if (need == PairingPage.Need.NOTHING || current !== this || !AutomaticPairing.reads(this)) {
            buildNumberSince = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (need == PairingPage.Need.BUILD_NUMBER) { if (buildNumberSince == 0L) { buildNumberSince = now; told = false } }
        else { buildNumberSince = 0L; PhonePairingService.snapshot.attempt?.let { begin(it, now) } }
        runCatching { step(need, now) }.onFailure { AppLog.i("PHONE pairing reader: ${it.javaClass.simpleName}", false) }
        look(if (need == PairingPage.Need.BUILD_NUMBER) LOOK_SOON_MS else LOOK_AGAIN_MS)
    }

    private fun step(need: PairingPage.Need, now: Long) {
        if (need == PairingPage.Need.BUILD_NUMBER && WirelessDebugging.developerOptions(this)) return
        val root = rootInActiveWindow?.takeIf { it.packageName == settingsApp }
        val elements = ArrayList<AccessibilityNodeInfo>()
        val nodes = root?.let { flatten(it, elements) }.orEmpty()
        when (val step = PairingPage.next(nodes, words(), need, WirelessDebugging.state(this), pageFirst = Build.VERSION.SDK_INT >= 37)) {
            PairingPage.Step.Wait -> if (need == PairingPage.Need.BUILD_NUMBER && !told && now - buildNumberSince > TELL_AFTER_MS) {
                // Some manufacturers keep the row on a page of its own.
                told = true
                Handler(Looper.getMainLooper()).post { Toast.makeText(this, DeveloperOptionsPolicy.whereToTap(Build.MANUFACTURER), Toast.LENGTH_LONG).show() }
            }
            is PairingPage.Step.Tap -> {
                val element = elements[step.node]
                if (step.touch == PairingPage.Touch.BUILD_NUMBER) {
                    told = true
                    if (buildTaps.mayTap(step.touch, now)) element.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } else if (step.touch == PairingPage.Touch.SCROLL) {
                    val page = nodes.mapNotNull { it.text }
                    if (!rest.ready(page, now) || !pace.mayTap(step.touch, now)) return
                    val past = PairingPage.past(nodes, words())
                    val done = search.look(past) { scroll(element, it) }
                    // Counts only, never what stands on the page.
                    AppLog.i("PHONE pairing reader: SCROLL done=$done back=${search.back} past=$past texts=${page.size} arrived=${rest.arrived(page)}", false)
                    rest.scrolled(now)
                } else if (pace.mayTap(step.touch, now)) {
                    val done = element.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    AppLog.i("PHONE pairing reader: ${step.touch.name} done=$done", false)
                }
            }
            is PairingPage.Step.Code -> {
                val attempt = PhonePairingService.replyAttempt()
                if (attempt != null && pace.mayEnter(step, now)) {
                    val taken = PhonePairingService.submitCode(this, attempt, step.digits, step.port)
                    AppLog.i("PHONE pairing reader: the code was read, taken=$taken port=${step.port != null}", false)
                }
            }
        }
    }

    /** The settings app names its own rows, so the reader works in every language of the phone. */
    private fun words(): PageLabels {
        val config = Configuration(Resources.getSystem().configuration)
        val language = config.locales.toLanguageTags()
        labels?.takeIf { it.first == language }?.let { return it.second }
        val theirs = runCatching { createPackageContext(settingsApp, 0).createConfigurationContext(config).resources }.getOrNull()
        val found = PageLabels.of { name ->
            runCatching {
                @android.annotation.SuppressLint("DiscouragedApi") // The names belong to another app.
                val id = theirs?.getIdentifier(name, "string", settingsApp) ?: 0
                if (id == 0) null else theirs?.getString(id)
            }.getOrNull()
        }
        labels = language to found
        return found
    }

    /** Only a page that belongs to the system itself. */
    private fun settingsPackage(): String = runCatching {
        packageManager.resolveActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), 0)?.activityInfo?.applicationInfo
            ?.takeIf { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }?.packageName
    }.getOrNull() ?: SETTINGS

    private fun comeBack(page: Class<out Activity>) {
        runCatching {
            startActivity(Intent(this, page).putExtra(SettingsTrip.EXTRA_CAME_BACK, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { AppLog.i("PHONE pairing reader: Android kept its page open", false) }
    }

    companion object {
        private const val SETTINGS = "com.android.settings"
        private const val LOOK_SOON_MS = 150L
        private const val LOOK_AGAIN_MS = 500L
        private const val TELL_AFTER_MS = 4_000L
        private const val MOST_NODES = 600
        private val pace = PairingPace()
        @Volatile private var search = RowSearch()
        @Volatile private var rest = PageRest()
        @Volatile private var buildTaps = PairingPace()

        @Volatile internal var current: PairingCodeReader? = null
            private set
        internal val helpless: Boolean get() = pace.helpless(SystemClock.elapsedRealtime())

        /** The activation waits for something on Android's pages from now on. */
        internal fun wake() {
            PhonePairingService.snapshot.attempt?.let { begin(it, SystemClock.elapsedRealtime()) }
            current?.look(0)
        }
        private fun begin(attempt: String, now: Long) { if (pace.begin(attempt, now)) { search = RowSearch(); rest = PageRest() } }
        /** The activation has reached its next stage. */
        internal fun moved() = pace.moved(SystemClock.elapsedRealtime())

        internal fun scroll(list: AccessibilityNodeInfo, back: Boolean): Boolean = list.performAction(
            if (back) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)

        internal fun flatten(root: AccessibilityNodeInfo, elements: MutableList<AccessibilityNodeInfo>): List<PageNode> {
            val nodes = ArrayList<PageNode>()
            fun add(element: AccessibilityNodeInfo, parent: Int) {
                if (nodes.size >= MOST_NODES) return
                val index = nodes.size
                elements += element
                nodes += PageNode(parent, element.text?.toString(), element.viewIdResourceName, element.contentDescription?.toString(),
                    element.isClickable, element.isCheckable, element.isChecked, element.isScrollable, element.isPassword,
                    element.isEnabled)
                for (child in 0 until element.childCount) element.getChild(child)?.let { add(it, index) }
            }
            add(root, -1)
            return nodes
        }

        internal fun beginBuildNumber() { buildTaps = PairingPace(); current?.look(0) }
    }
}
