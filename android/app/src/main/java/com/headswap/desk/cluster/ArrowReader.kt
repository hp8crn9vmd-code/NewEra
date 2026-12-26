package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The direction of a drawn turn arrow, from its shape alone. Navigation apps tell the distance in the language of the
 * phone, but every one of them draws the same arrow: a stem that starts at the bottom and ends in a head. The reader
 * walks along the stem and looks where it points when the head begins. Anything else, such as a logo, a pin, a flag or
 * a lane picture with several arms, has no direction here: a wrong arrow in front of the driver is worse than none.
 */
internal object ArrowReader {
    const val SIDE = 48

    /** [argb]: SIDE × SIDE pixels. The arrow stands free, or on a plate of one colour. */
    fun picture(argb: IntArray): Int? {
        read(IntArray(argb.size) { argb[it] ushr 24 })?.let { return it }
        val plate = argb.filter { it ushr 24 > 200 }.groupingBy { it and 0xF8F8F8 }.eachCount().maxByOrNull { it.value } ?: return null
        if (plate.value < argb.size / 3) return null
        return read(IntArray(argb.size) { at ->
            val pixel = argb[at]
            if (pixel ushr 24 <= 200) 0 else listOf(16, 8, 0).maxOf { abs((pixel shr it and 0xF8) - (plate.key shr it and 0xF8)) }
        })
    }

    /** [alpha]: SIDE × SIDE values. A faint second road behind the arrow doesn't count. */
    fun read(alpha: IntArray): Int? {
        require(alpha.size == SIDE * SIDE)
        val strongest = alpha.max()
        if (strongest < 64) return null
        val solid = BooleanArray(alpha.size) { alpha[it] * 2 > strongest }
        val points = solid.indices.filter { solid[it] }
        val left = points.minOf { it % SIDE }; val right = points.maxOf { it % SIDE }
        val top = points.first() / SIDE; val bottom = points.last() / SIDE
        val size = maxOf(right - left, bottom - top) + 1
        // Too small to tell, or filled like a logo.
        if (size < SIDE / 3 || points.size > 0.5 * (right - left + 1) * (bottom - top + 1)) return null
        if (hasHole(solid)) return null
        // The head of a U-turn may reach down as far as the stem does. Then only one of the two starts a stem.
        val feet = parts(points.filterTo(HashSet()) { it / SIDE >= bottom - 1 })
        return feet.mapNotNull { walk(solid, points.size, it, size) }.singleOrNull()
    }

    private fun walk(solid: BooleanArray, total: Int, foot: Set<Int>, size: Int): Int? {
        val far = distances(solid, foot)
        if (far.size < total * 0.98) return null // Several pieces.
        val rings = Array(far.values.max().toInt() + 1) { HashSet<Int>() }
        far.forEach { (point, distance) -> rings[distance.toInt()].add(point) }
        val line = ArrayList<Pair<Double, Double>>()
        val widths = ArrayList<Int>()
        var passed = 2 // The end of the stem may be round.
        // A bend can be sharp and as wide as a head, but the stem goes on behind it.
        val bend = ArrayList<Set<Int>>()
        for (ring in rings.drop(passed)) {
            val usual = widths.sorted().getOrNull(widths.size / 2) ?: ring.size
            fun stem(part: Set<Int>) = part.size >= 0.6 * usual && part.size <= 1.7 * usual && parts(part).size == 1
            bend += ring
            // The tip of a filled head is as thin as the stem, but only for a moment.
            val goesOn = if (bend.size == 1) stem(ring) else bend.size > 4 &&
                bend.takeLast(4).let { last -> last.all { stem(it) } && ring.size >= 0.7 * last.first().size }
            if (!goesOn) {
                if (bend.size > size / 4 + 4) break
                continue
            }
            for (part in bend) {
                widths += part.size
                line += part.sumOf { it % SIDE + 0.5 } / part.size to part.sumOf { it / SIDE + 0.5 } / part.size
            }
            passed += bend.size
            bend.clear()
        }
        val usual = widths.sorted().getOrNull(widths.size / 2) ?: return null
        val head = rings.size - passed
        // A real head is short, and wider than its stem.
        if (line.size < 0.35 * size || usual > size / 4 || head > 0.6 * size || head < 1) return null
        val behind = rings.drop(passed).sumOf { it.size }
        if (behind < 1.3 * usual * head) return null
        // The head has to lie across the end of the stem, as much on one side as on the other.
        val course = Math.toRadians(heading(line[line.lastIndex - reach(size)], line.last()))
        val tip = rings.drop(passed).flatten()
        val aside = tip.sumOf { (it % SIDE + 0.5 - line.last().first) * cos(course) + (it / SIDE + 0.5 - line.last().second) * sin(course) }
        if (abs(aside / tip.size) > 0.15 * size) return null
        return direction(line, size)
    }

    private fun direction(line: List<Pair<Double, Double>>, size: Int): Int? {
        val reach = reach(size)
        fun heading(from: Int, to: Int) = heading(line[from], line[to])
        if (abs(heading(0, reach)) > 30) return null
        var turned = heading(0, reach)
        var last = turned
        var most = turned
        var least = turned
        for (end in reach + 1..line.lastIndex) {
            val now = heading(end - reach, end)
            var step = now - last
            if (step > 180) step -= 360 else if (step < -180) step += 360
            turned += step
            last = now
            most = maxOf(most, turned)
            least = min(least, turned)
        }
        // Round the island one way and out the other way.
        if (most > 50 && least < -50 || abs(turned) > 225) return AaMeta.T_RING
        // A bend that comes back is a change of lane, not a turn.
        return when (abs(turned)) {
            in 0.0..18.0 -> if (maxOf(most, -least) < 35) AaMeta.T_FRONT else null
            in 18.0..67.0 -> if (turned > 0) AaMeta.T_RIGHT_FRONT else AaMeta.T_LEFT_FRONT
            in 67.0..112.0 -> if (turned > 0) AaMeta.T_RIGHT else AaMeta.T_LEFT
            in 112.0..160.0 -> if (turned > 0) AaMeta.T_RIGHT_BACK else AaMeta.T_LEFT_BACK
            else -> AaMeta.T_BACK
        }
    }

    /** How much of the stem gives a direction. */
    private fun reach(size: Int): Int = maxOf(3, size / 6)

    /** 0 is up, clockwise. */
    private fun heading(from: Pair<Double, Double>, to: Pair<Double, Double>): Double =
        Math.toDegrees(atan2(to.first - from.first, from.second - to.second))

    private fun around(point: Int): List<Int> {
        val x = point % SIDE; val y = point / SIDE
        val near = ArrayList<Int>(8)
        for (dy in -1..1) for (dx in -1..1)
            if ((dx != 0 || dy != 0) && x + dx in 0 until SIDE && y + dy in 0 until SIDE) near += point + dy * SIDE + dx
        return near
    }

    private fun distances(solid: BooleanArray, from: Set<Int>): Map<Int, Double> {
        val best = HashMap<Int, Double>()
        val open = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        for (point in from) { best[point] = 0.0; open += 0.0 to point }
        while (true) {
            val (distance, point) = open.poll() ?: break
            if (distance > best.getValue(point)) continue
            for (next in around(point)) {
                if (!solid[next]) continue
                val total = distance + hypot((next % SIDE - point % SIDE).toDouble(), (next / SIDE - point / SIDE).toDouble())
                if (total < (best[next] ?: Double.MAX_VALUE)) { best[next] = total; open += total to next }
            }
        }
        return best
    }

    private fun parts(points: Set<Int>): List<Set<Int>> {
        val rest = HashSet(points)
        val parts = ArrayList<Set<Int>>()
        while (rest.isNotEmpty()) {
            val part = HashSet<Int>()
            val open = ArrayDeque(listOf(rest.first().also { rest -= it }))
            while (true) {
                val point = open.removeLastOrNull() ?: break
                part += point
                for (next in around(point)) if (rest.remove(next)) open += next
            }
            parts += part
        }
        return parts
    }

    /** Background that the edge of the picture cannot reach. */
    private fun hasHole(solid: BooleanArray): Boolean {
        val seen = BooleanArray(solid.size)
        val open = ArrayDeque<Int>()
        fun visit(point: Int) { if (!solid[point] && !seen[point]) { seen[point] = true; open += point } }
        for (i in 0 until SIDE) { visit(i); visit((SIDE - 1) * SIDE + i); visit(i * SIDE); visit(i * SIDE + SIDE - 1) }
        while (true) {
            val point = open.removeLastOrNull() ?: break
            val x = point % SIDE
            if (x > 0) visit(point - 1)
            if (x < SIDE - 1) visit(point + 1)
            if (point >= SIDE) visit(point - SIDE)
            if (point < (SIDE - 1) * SIDE) visit(point + SIDE)
        }
        return solid.indices.count { !solid[it] && !seen[it] } > 4
    }
}
