package com.headswap.desk.ui

import android.content.Context
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.aa.AaCreds
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.AaServerCheck
import com.headswap.desk.aa.AaState

/** State summary for the home screen and the notification. Pure logic without Android: calculated from Inputs. */
enum class Phase { OFF, WAITING, CONNECTED, RECONNECTING, PARKED, ERROR }

enum class StageState { DONE, ACTIVE, PAUSE, ERR, TODO, PEND }

enum class Tone { PRI, OK, WARN, ERR }

enum class HeroIcon { POWER, PLUG, CAR, CAR_USB, CAR_WIFI, REFRESH, ALERT }

enum class PrimaryAction { START_SERVER }

enum class OutlineAction { OPEN_AA }

data class HomeState(
    val phase: Phase,
    val tone: Tone,
    val icon: HeroIcon,
    val title: UiText,
    val sub: UiText,
    val stages: List<Pair<UiText, Pair<StageState, UiText>>>,
    /** Remaining seconds of grace (only RECONNECTING), otherwise -1. */
    val graceLeftS: Int,
    val graceTotalS: Int,
    val primary: PrimaryAction?,
    val outline: OutlineAction?,
    val logLink: Boolean,
    val showChain: Boolean,
    val notifTitle: UiText,
    val notifText: UiText,
)

class Inputs(
    val bridgeRunning: Boolean,
    val aaStatus: String,
    val protocolKnown: Boolean,
    /**
     * The AA head unit server is running, by the check made when the screen opened; null - not checked or the check
     * gave no answer.
     */
    val serverRunning: Boolean? = null,
    /**
     * A connected session ended (a USB drop or "Stop"), AA was closed properly: the head unit server should have stayed
     * up.
     */
    val ended: Boolean,
    val graceLeftS: Int,
    val graceTotalS: Int,
    val usbAudio: Boolean,
    /** The bridge does not start because of a setting (no head unit certificate): text for the user. */
    val setupError: UiText? = null,
    /** Video size on the HU ("1280×720"): the actual mode of the session. */
    val videoRes: String = "1280×720",
    /** The session runs over Wi-Fi: CarLife and audio reach the HU over the air, there is no cable. */
    val wireless: Boolean = false,
    /**
     * For how many ms in a row the head unit server has refused (ECONNREFUSED) the bridge's real connections; 0 = it
     * does not refuse.
     */
    val refusedForMs: Long = 0,
    /** How many bridge attempts in a row were accepted over TCP without VERSION_RESPONSE (a hung server). */
    val versionHangs: Int = 0,
    /**
     * A real AA session was established at least once: the head unit server worked. Without this "not responding" is
     * not shown (a newcomer sees "Start the head unit server").
     */
    val serverWorked: Boolean = false,
    /**
     * The refusal is outside the ~10 s window after our session closed: on a fresh start of the bridge the head unit
     * server is not running, there is nothing to wait for.
     */
    val refusedFresh: Boolean = false,
    /** An automatic check of the head unit server is running (a short AA session, ~1 s). */
    val serverChecking: Boolean = false,
)

object HomeLogic {
    /**
     * A refusal of the head unit server shorter than this is normal: after ByeBye AA listens on the port again after
     * about 6 s.
     */
    const val REFUSED_DOWN_MS = 15_000L

    /** This many attempts in a row with "TCP but no VERSION_RESPONSE" - the server is hung. */
    const val HANGS_DOWN = 2

    val LABELS = listOf(
        UiText.res(R.string.home_stage_server), UiText.res(R.string.home_stage_headunit), UiText.res(R.string.home_stage_aa),
        UiText.res(R.string.home_stage_video), UiText.res(R.string.home_stage_audio),
    )
    private val NONE = UiText.raw("")
    private val CARLIFE = UiText.raw("CarLife 2.0")
    private val CARLIFE_WIFI = UiText.raw("CarLife 2.0 · Wi-Fi")
    private val TEXT_START_CHAIN = UiText.res(R.string.home_sub_start_chain)

    fun compute(i: Inputs): HomeState {
        val st = i.aaStatus
        val reconnecting = i.bridgeRunning && "USB lost" in st
        val connected = i.bridgeRunning && st.startsWith("bridge: AA -> CarLife")
        val refused = i.bridgeRunning && "waiting for head unit server" in st
        val total = if (i.graceTotalS > 0) i.graceTotalS else 8
        // there is a cable, the bridge is trying to connect, but the server, which used to work, does not answer real
        // attempts
        val serverDown = i.bridgeRunning && i.serverWorked && (i.refusedForMs >= REFUSED_DOWN_MS || i.versionHangs >= HANGS_DOWN)
        return when {
            i.setupError != null && !i.bridgeRunning -> state(
                Phase.ERROR, Tone.ERR, HeroIcon.ALERT, UiText.res(R.string.home_title_no_bridge), i.setupError,
                listOf(
                    StageState.ERR to UiText.res(R.string.home_stage_no_cert), StageState.PEND to NONE, StageState.PEND to NONE,
                    StageState.PEND to NONE, StageState.PEND to NONE,
                ),
                logLink = true,
                notifTitle = UiText.res(R.string.home_title_no_bridge), notifText = i.setupError,
            )
            reconnecting -> {
                val left = i.graceLeftS.coerceAtLeast(0)
                state(
                    Phase.RECONNECTING, Tone.WARN, HeroIcon.REFRESH, UiText.res(R.string.home_title_reconnecting),
                    UiText.res(R.string.home_sub_reconnecting, total),
                    listOf(
                        StageState.DONE to UiText.res(R.string.home_stage_holds), StageState.ACTIVE to UiText.res(R.string.home_stage_reconnecting),
                        StageState.PAUSE to UiText.res(R.string.home_stage_paused), StageState.PAUSE to UiText.res(R.string.home_stage_paused),
                        StageState.PAUSE to UiText.res(R.string.home_stage_paused),
                    ),
                    graceLeft = left, graceTotal = total,
                    notifText = UiText.res(R.string.notif_reconnecting, left),
                )
            }
            connected -> state(
                Phase.CONNECTED, Tone.OK, if (i.wireless) HeroIcon.CAR_WIFI else HeroIcon.CAR_USB, UiText.res(R.string.home_title_ok),
                UiText.res(if (i.wireless) R.string.home_sub_ok_wifi else R.string.home_sub_ok),
                listOf(
                    StageState.DONE to UiText.res(R.string.home_stage_working),
                    StageState.DONE to if (i.wireless) CARLIFE_WIFI else CARLIFE,
                    StageState.DONE to UiText.res(R.string.home_stage_connected),
                    StageState.DONE to UiText.raw(i.videoRes),
                    // the "Audio through Headswap" setting (formerly "Audio over USB") is audio over the CarLife
                    // channel; without a cable it goes over Wi-Fi
                    if (i.usbAudio) StageState.DONE to UiText.raw(if (i.wireless) "Wi-Fi" else "USB")
                    else StageState.PEND to UiText.res(R.string.home_stage_off),
                ),
                notifText = UiText.res(
                    when {
                        !i.usbAudio -> R.string.notif_video
                        i.wireless -> R.string.notif_video_wifi
                        else -> R.string.notif_video_usb
                    },
                ),
            )
            serverDown -> serverDownState()
            // "Start the head unit server" right away if the server has not worked, the refusal is outside the window
            // after our session closed, or the check said "refused". A short refusal after ByeBye from a server that
            // worked is normal until AA listens again; wait as for a usual connection. A check result of "running" is
            // also simply "Connecting"
            refused && i.serverRunning != true && (!i.serverWorked || i.refusedFresh || i.serverRunning == false) -> state(
                Phase.OFF, Tone.PRI, HeroIcon.POWER, UiText.res(R.string.home_title_off),
                UiText.res(R.string.home_sub_refused, TEXT_START_CHAIN),
                listOf(
                    StageState.TODO to UiText.res(R.string.home_stage_not_started), StageState.DONE to CARLIFE, StageState.PEND to NONE,
                    StageState.PEND to NONE, StageState.PEND to NONE,
                ),
                primary = PrimaryAction.START_SERVER, showChain = true,
                notifText = UiText.res(R.string.notif_server_off),
            )
            i.bridgeRunning -> state(
                Phase.WAITING, Tone.PRI, HeroIcon.PLUG, UiText.res(R.string.home_title_connecting),
                UiText.res(if ("disconnected" in st) R.string.home_sub_aa_dropped else R.string.home_sub_cable_ok),
                listOf(
                    StageState.ACTIVE to UiText.res(R.string.home_stage_connecting),
                    if (i.protocolKnown) StageState.DONE to CARLIFE else StageState.ACTIVE to UiText.res(R.string.home_stage_handshake),
                    StageState.PEND to NONE, StageState.PEND to NONE, StageState.PEND to NONE,
                ),
                notifText = UiText.res(R.string.notif_cable_waiting),
            )
            i.serverRunning == false -> offState()
            i.ended -> parkedState(i.serverRunning == true)
            i.serverRunning == true -> state(
                Phase.WAITING, Tone.PRI, HeroIcon.PLUG, UiText.res(R.string.home_title_ready),
                UiText.res(R.string.home_sub_ready),
                listOf(
                    StageState.DONE to UiText.res(R.string.home_stage_started),
                    StageState.ACTIVE to UiText.res(R.string.home_stage_wait_cable),
                    StageState.PEND to NONE, StageState.PEND to NONE, StageState.PEND to NONE,
                ),
                outline = OutlineAction.OPEN_AA,
                notifText = UiText.res(R.string.notif_server_started),
            )
            i.serverChecking -> state(
                Phase.WAITING, Tone.PRI, HeroIcon.POWER, UiText.res(R.string.home_title_checking), UiText.res(R.string.home_sub_checking),
                listOf(
                    StageState.ACTIVE to UiText.res(R.string.home_stage_checking), StageState.PEND to NONE, StageState.PEND to NONE,
                    StageState.PEND to NONE, StageState.PEND to NONE,
                ),
                notifText = UiText.res(R.string.home_title_checking),
            )
            // the check gave no answer or has not been made: we do not know whether the head unit server is running
            else -> unknownState()
        }
    }

    /** "Start the head unit server": the check got a refusal or the server is hung. */
    private fun offState() = state(
        Phase.OFF, Tone.PRI, HeroIcon.POWER, UiText.res(R.string.home_title_off), TEXT_START_CHAIN,
        listOf(
            StageState.TODO to UiText.res(R.string.home_stage_not_started), StageState.PEND to NONE, StageState.PEND to NONE,
            StageState.PEND to NONE, StageState.PEND to NONE,
        ),
        primary = PrimaryAction.START_SERVER, showChain = true,
        notifText = UiText.res(R.string.notif_server_off),
    )

    /** "Check the head unit server": the check gave no answer, so claim neither "running" nor "not running". */
    private fun unknownState() = state(
        Phase.OFF, Tone.PRI, HeroIcon.POWER, UiText.res(R.string.home_title_unknown), UiText.res(R.string.home_sub_unknown),
        listOf(
            StageState.PEND to UiText.res(R.string.home_stage_unknown), StageState.PEND to NONE, StageState.PEND to NONE,
            StageState.PEND to NONE, StageState.PEND to NONE,
        ),
        primary = PrimaryAction.START_SERVER,
        notifText = UiText.res(R.string.notif_server_unknown),
    )

    /**
     * "Car disconnected": the bridge itself properly closed an established session (ByeBye). Stays until a new cable.
     * [serverKnownUp] - a check after the trip confirmed that the head unit server stayed up; otherwise a neutral text.
     */
    private fun parkedState(serverKnownUp: Boolean) = state(
        Phase.PARKED, Tone.PRI, HeroIcon.CAR, UiText.res(R.string.home_title_parked),
        UiText.res(if (serverKnownUp) R.string.home_sub_parked else R.string.home_sub_parked_unknown),
        listOf(
            StageState.DONE to UiText.res(R.string.home_stage_working),
            StageState.PEND to UiText.res(R.string.home_stage_hu_parked), StageState.PEND to NONE,
            StageState.PEND to NONE, StageState.PEND to NONE,
        ),
        notifText = UiText.res(if (serverKnownUp) R.string.notif_parked else R.string.notif_parked_unknown),
    )

    /**
     * "The head unit server is not responding": the bridge's real connections get no answer (a refusal longer than
     * REFUSED_DOWN_MS or HANGS_DOWN hangs), the server must be turned on again.
     */
    private fun serverDownState() = state(
        Phase.ERROR, Tone.ERR, HeroIcon.ALERT, UiText.res(R.string.home_title_server_down), UiText.res(R.string.home_sub_server_down),
        listOf(
            StageState.ERR to UiText.res(R.string.home_stage_no_answer), StageState.PEND to NONE, StageState.PEND to NONE,
            StageState.PEND to NONE, StageState.PEND to NONE,
        ),
        primary = PrimaryAction.START_SERVER, logLink = true,
        notifText = UiText.res(R.string.notif_server_down),
    )

    private fun state(
        phase: Phase, tone: Tone, icon: HeroIcon, title: UiText, sub: UiText,
        stages: List<Pair<StageState, UiText>>,
        primary: PrimaryAction? = null, outline: OutlineAction? = null, logLink: Boolean = false,
        showChain: Boolean = false, graceLeft: Int = -1, graceTotal: Int = 0,
        notifTitle: UiText = title, notifText: UiText,
    ) = HomeState(
        phase, tone, icon, title, sub, LABELS.zip(stages), graceLeft, graceTotal,
        primary, outline, logLink, showChain, notifTitle, notifText,
    )
}

/**
 * An observable summary (only reads CarLifeState/AaState plus what the UI part itself knows): collects Inputs and
 * remembers transitions (whether the session dropped, when it connected, until when grace holds). Called from the main
 * thread: by the screen and the notification ticker.
 */
object HeadswapStatus {
    private var prevRunning = false
    private var sawConnected = false
    private var ended = false
    private var graceDeadline = 0L
    private var graceTotalS = 0
    var connectedSince = 0L
        private set

    private val graceRe = Regex("""kept alive for\s+(\d+)\s*s""")

    /**
     * The user tapped "Open Android Auto" (going to turn the head unit server on): clear "Car disconnected". The check
     * on returning to the screen will tell whether the server is running.
     */
    fun markServerRequested() {
        ended = false
        AaServerCheck.forgetAuto()
    }

    fun inputs(ctx: Context): Inputs {
        val now = SystemClock.elapsedRealtime()
        val running = CarLifeState.running
        val st = AaState.status
        val connectedNow = running && st.startsWith("bridge: AA -> CarLife")
        val reconnectingNow = running && "USB lost" in st

        if (running && !prevRunning) {
            ended = false
            sawConnected = false
            connectedSince = 0
            AaServerCheck.forgetAuto()      // after a trip the server may have crashed: the check result from before it is no longer valid
        }
        if (connectedNow || reconnectingNow) sawConnected = true
        if (connectedNow) {
            if (connectedSince == 0L) connectedSince = System.currentTimeMillis()
        } else if (!reconnectingNow) {
            connectedSince = 0
        }
        if (reconnectingNow) {
            if (graceDeadline == 0L) {
                graceTotalS = graceRe.find(st)?.groupValues?.get(1)?.toIntOrNull() ?: 8
                graceDeadline = now + graceTotalS * 1000L
            }
        } else {
            graceDeadline = 0
        }
        if (!running && prevRunning) {
            if (sawConnected) ended = true
            sawConnected = false
            connectedSince = 0
        }
        prevRunning = running

        val aaPrefs = AaPrefs(ctx)
        // AaConnector knows about established sessions only within the process; the flag is stored so that it survives
        // an app restart
        if (AaState.serverFailures.worked && !aaPrefs.serverWorked) aaPrefs.serverWorked = true
        val serverWorked = aaPrefs.serverWorked
        val left = if (graceDeadline > 0) ((graceDeadline - now + 999) / 1000).toInt() else -1
        return Inputs(
            bridgeRunning = running,
            aaStatus = st,
            protocolKnown = CarLifeState.protocol != "-",
            serverRunning = AaServerCheck.autoRunning,
            serverChecking = AaServerCheck.autoBusy,
            ended = ended,
            graceLeftS = left,
            graceTotalS = graceTotalS,
            usbAudio = aaPrefs.usbAudio,
            // the known "no certificate" text is replaced with a resource, other errors are shown as is
            setupError = AaState.setupError?.let { if (it == AaCreds.MISSING_TEXT) UiText.res(R.string.home_err_no_cert) else UiText.raw(it) },
            videoRes = (CarLifeState.videoMode ?: aaPrefs.videoGeometry.effective(aaPrefs.transcode)).outLabel,
            wireless = CarLifeState.wirelessSession,
            refusedForMs = AaState.serverFailures.refusedForMs,
            versionHangs = AaState.serverFailures.versionHangs,
            serverWorked = serverWorked,
            refusedFresh = AaState.serverFailures.refusedFresh,
        )
    }

    fun current(ctx: Context): HomeState = HomeLogic.compute(inputs(ctx))

    /** Whether the USB accessory is connected (for the hints on the screen). */
    fun accessoryPresent(ctx: Context): Boolean =
        ctx.getSystemService(UsbManager::class.java).accessoryList?.isNotEmpty() == true
}
