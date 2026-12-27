package com.headswap.desk.cluster

import android.app.assist.AssistStructure
import android.os.Process
import android.view.View
import com.headswap.desk.dex.ShellDisplayIme
import com.headswap.desk.BuildConfig

internal sealed interface ShellManeuverSample {
    data object Unavailable : ShellManeuverSample
    data object VisibleWithoutHint : ShellManeuverSample
    data class Card(val packageName: String, val arrowLabel: String, val distance: String,
        val unit: String, val languageTags: String, val road: String = "") : ShellManeuverSample

    fun encode(): Array<String>? = when (this) {
        Unavailable -> null
        VisibleWithoutHint -> emptyArray()
        is Card -> arrayOf(packageName, arrowLabel, distance, unit, languageTags).let {
            if (road.isEmpty()) it else it + road
        }
    }

    companion object {
        fun decode(fields: Array<out String?>?): ShellManeuverSample {
            if (fields == null) return Unavailable
            if (fields.isEmpty()) return VisibleWithoutHint
            if (fields.size !in 5..6) return Unavailable
            val pkg = fields[0]?.takeIf { it in YandexGuidanceCard.PACKAGES } ?: return Unavailable
            val arrow = fields[1]?.takeIf { it.isNotBlank() && it.length <= 120 } ?: return Unavailable
            val number = fields[2]?.takeIf { it.isNotBlank() && it.length <= 24 } ?: return Unavailable
            val unit = fields[3]?.takeIf { it.isNotBlank() && it.length <= 16 } ?: return Unavailable
            val tags = fields[4]?.takeIf { it.length <= 80 } ?: return Unavailable
            if (listOf(arrow, number, unit, tags).any { value -> value.any(Char::isISOControl) }) return Unavailable
            val road = if (fields.size == 6) fields[5]?.takeIf {
                it.length <= YandexNextRoad.MAX_CHARS && it.none(Char::isISOControl)
            } ?: return Unavailable else ""
            return Card(pkg, arrow, number, unit, tags, road)
        }
    }
}

/** Task-specific Assist for an owned HU window. No global assistant, accessibility or screenshot. */
internal object ShellYandexGuidance {
    private const val TIMEOUT_MS = 650L
    private const val MAX_NODES = 2500

    /** Blocking, off the UI/IME/panel thread. Discard late responses and switched/removed tasks. */
    fun read(displayId: Int, displayOwnerUid: Int, userId: Int, includeRoad: Boolean = false): ShellManeuverSample {
        val caller = when (Process.myUid()) {
            0, 2000 -> "com.android.shell"
            displayOwnerUid -> BuildConfig.APPLICATION_ID
            else -> return ShellManeuverSample.Unavailable
        }
        return readAuthorized(displayId, userId, caller, includeRoad) { ShellDisplayIme.requireOwned(displayId, displayOwnerUid) }
    }

    /** Native VDM ownership and the package requesting Assist belong to different UIDs. */
    fun readDelegated(displayId: Int, userId: Int, includeRoad: Boolean = false, requireOwnership: () -> Unit): ShellManeuverSample {
        if (Process.myUid() % 100000 < 10000) return ShellManeuverSample.Unavailable
        return readAuthorized(displayId, userId, BuildConfig.APPLICATION_ID, includeRoad, requireOwnership)
    }

    private fun readAuthorized(displayId: Int, userId: Int, caller: String, includeRoad: Boolean,
        requireOwnership: () -> Unit): ShellManeuverSample {
        return ShellAssist.read(displayId, userId, caller, TIMEOUT_MS, { it in YandexGuidanceCard.PACKAGES }, requireOwnership) {
            structure, pkg -> readStructure(structure, displayId, pkg, includeRoad)
        } ?: ShellManeuverSample.Unavailable
    }

    private fun readStructure(structure: AssistStructure, displayId: Int, pkg: String, includeRoad: Boolean): ShellManeuverSample {
        val roots = (0 until structure.windowNodeCount).map(structure::getWindowNodeAt)
            .filter { it.displayId == displayId }
        if (roots.size != 1) return ShellManeuverSample.Unavailable
        val stack = ArrayDeque<AssistStructure.ViewNode>()
        stack.addLast(roots.single().rootViewNode)
        var visited = 0
        var balloon: AssistStructure.ViewNode? = null
        var hiddenPrimary = false
        while (stack.isNotEmpty()) {
            if (++visited > MAX_NODES) return ShellManeuverSample.Unavailable
            val node = stack.removeLast()
            if (node.idEntry == "next_upcoming_maneuver") continue
            if (node.idEntry == ForegroundYandexManeuver.PRIMARY && node.idPackage == pkg) {
                if (node.visibility != View.VISIBLE) { hiddenPrimary = true; continue }
                if (balloon != null) return ShellManeuverSample.Unavailable
                balloon = node
                continue
            }
            if (node.visibility != View.VISIBLE) continue
            for (i in 0 until node.childCount) stack.addLast(node.getChildAt(i))
        }
        val primary = balloon ?: return if (hiddenPrimary) ShellManeuverSample.VisibleWithoutHint else ShellManeuverSample.Unavailable
        if (primary.childCount > 100) return ShellManeuverSample.Unavailable
        val values = HashMap<String, AssistStructure.ViewNode>()
        val ids = setOf(ForegroundYandexManeuver.ARROW, ForegroundYandexManeuver.DISTANCE, ForegroundYandexManeuver.UNIT)
        for (i in 0 until primary.childCount) {
            val child = primary.getChildAt(i)
            if (child.visibility != View.VISIBLE || child.idPackage != pkg) continue
            val id = child.idEntry ?: continue
            if (id == ForegroundYandexManeuver.VIA) return ShellManeuverSample.VisibleWithoutHint
            if (id in ids && values.put(id, child) != null) return ShellManeuverSample.Unavailable
        }
        val arrow = values[ForegroundYandexManeuver.ARROW] ?: return ShellManeuverSample.Unavailable
        val label = arrow.contentDescription ?: return ShellManeuverSample.Unavailable
        val distance = values[ForegroundYandexManeuver.DISTANCE]?.text ?: return ShellManeuverSample.Unavailable
        val unit = values[ForegroundYandexManeuver.UNIT]?.text ?: return ShellManeuverSample.Unavailable
        if (label.length > 120 || distance.length > 24 || unit.length > 16) return ShellManeuverSample.Unavailable
        val road = YandexNextRoad.read(primary, pkg, includeRoad, assistTree)
        return ShellManeuverSample.decode(arrayOf(pkg, label.toString(), distance.toString(),
            unit.toString(), arrow.localeList?.toLanguageTags().orEmpty(), road))
    }

    private val assistTree = object : YandexNextRoad.Tree<AssistStructure.ViewNode> {
        override fun visible(node: AssistStructure.ViewNode) = node.visibility == View.VISIBLE
        override fun id(node: AssistStructure.ViewNode) = node.idEntry
        override fun pkg(node: AssistStructure.ViewNode) = node.idPackage
        override fun text(node: AssistStructure.ViewNode) = node.text?.toString()
        override fun childCount(node: AssistStructure.ViewNode) = node.childCount
        override fun child(node: AssistStructure.ViewNode, index: Int) = node.getChildAt(index)
    }
}
