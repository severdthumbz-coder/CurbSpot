package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.CurbBan
import com.curbspot.app.domain.model.CurbStretch
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.Sign
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.TimeLimit
import java.time.DayOfWeek
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** One row of the NYC DOT sign data. [x] and [y] are New York state plane feet. */
data class SignRow(
    val onStreet: String,
    val fromStreet: String,
    val toStreet: String,
    val side: String,
    val description: String,
    val arrow: String?,
    val distanceFeet: Int,
    val x: Double,
    val y: Double,
)

/** A fire hydrant, at [x] and [y] in state plane feet. */
data class Hydrant(val x: Double, val y: Double, val point: GeoPoint)

/** The curb of one block as its signs describe it, each side's stretches in order. */
data class PostedCurb(val stretches: List<CurbStretch>, val signs: List<Sign>)

/**
 * Works out which rules apply to which stretch of curb. A sign with one arrow applies from its post
 * that way; with two, both ways. A ban runs to the next post with any rule; cleaning and meter
 * rules run to the next post of their own kind. This is a reading of the signs, not a survey.
 */
object NycCurb {

    /** Farther than this from every signed block, and the block is not identified. */
    private const val MATCH_FEET = 150.0

    /** The data gives no block length, so the curb is taken to end this far past the last post. */
    private const val END_FEET = 20

    /** NYC bans parking within this distance of a hydrant, on either side of it. */
    const val HYDRANT_FEET = 15

    /** A hydrant farther than this from the line of the sign posts is on some other curb. */
    private const val CURB_FEET = 15.0

    fun read(
        rows: List<SignRow>,
        streetName: String,
        location: GeoPoint,
        hydrants: List<Hydrant> = emptyList(),
    ): PostedCurb? {
        // Spaces are dropped because the data spells some names both ways, such as "De Kalb".
        val wanted = streetKey(streetName).replace(" ", "")
        val here = statePlane(location)
        val block = rows.filter { streetKey(it.onStreet).replace(" ", "") == wanted }
            .groupBy { setOf(it.fromStreet, it.toStreet) }
            .values
            .mapNotNull { group -> distanceTo(group, here)?.let { it to group } }
            .filter { it.first <= MATCH_FEET }
            .minByOrNull { it.first }?.second ?: return null

        val stretches = mutableListOf<CurbStretch>()
        val signs = mutableListOf<Sign>()
        block.groupBy { it.side.trim().uppercase() to it.fromStreet }.forEach { (key, face) ->
            val side = sideOf(key.first) ?: return@forEach
            // The other side of the block shares the corner the distances are measured from.
            val sameCorner = block.filter { it.fromStreet == key.second }
            val direction = direction(face) ?: direction(sameCorner)
            val end = sameCorner.maxOf { it.distanceFeet } + END_FEET
            val cleared = cleared(face, direction, end, hydrants)
            stretches += stretches(side, face, direction, end, cleared)
            face.map { it.description }.distinct()
                .filter { NycSignText.read(it) != SignMeaning.Ignored }
                .map { Sign(side, NycSignText.display(it)) }
                .distinct()
                .let { signs += it }
        }
        return if (stretches.isEmpty()) null else PostedCurb(stretches, signs)
    }

    private enum class Family { BAN, CLEANING, METER }

    private class Placed(val at: Int, val meaning: SignMeaning, val forward: Boolean, val backward: Boolean)

    private fun stretches(
        side: StreetSide,
        face: List<SignRow>,
        direction: Pair<Double, Double>?,
        end: Int,
        cleared: List<IntRange>,
    ): List<CurbStretch> {
        val placed = face.mapNotNull { row ->
            val meaning = NycSignText.read(row.description)
            if (meaning == SignMeaning.Ignored) return@mapNotNull null
            val pointing = pointing(row.arrow, direction)
            Placed(row.distanceFeet.coerceIn(0, end), meaning, pointing >= 0, pointing <= 0)
        }
        val posts = placed.map { it.at }.distinct().sorted()

        /** Where a sign stops applying, going one way from its post. */
        fun reach(sign: Placed, forward: Boolean): Int {
            val family = family(sign.meaning)
            val beyond = if (forward) posts.filter { it > sign.at } else posts.filter { it < sign.at }.reversed()
            val stop = beyond.firstOrNull { post ->
                family == Family.BAN || placed.any { it.at == post && family(it.meaning) == family }
            }
            return stop ?: if (forward) end else 0
        }

        val spans = placed.flatMap { sign ->
            buildList {
                if (sign.forward) add(Triple(sign.at, reach(sign, true), sign.meaning))
                if (sign.backward) add(Triple(reach(sign, false), sign.at, sign.meaning))
            }
        }
        val cuts = (posts + 0 + end).distinct().sorted()
        return cuts.zipWithNext().map { (from, to) ->
            val here = spans.filter { it.first <= from && it.second >= to }.map { it.third }.distinct()
            CurbStretch(
                side = side,
                feet = to - from,
                bans = here.filterIsInstance<SignMeaning.Ban>().flatMap { ban ->
                    if (ban.windows.isEmpty()) {
                        listOf(CurbBan(ban.description, null))
                    } else {
                        ban.windows.map { CurbBan(ban.description, it) }
                    }
                }.distinct(),
                cleaning = here.filterIsInstance<SignMeaning.Cleaning>().flatMap { it.windows }.distinct(),
                meterHours = here.filterIsInstance<SignMeaning.Meter>().mapNotNull { it.hours }.minOrNull(),
                unclear = SignMeaning.Unclear in here,
                limits = here.filterIsInstance<SignMeaning.Meter>().flatMap { meter ->
                    val hours = meter.hours ?: return@flatMap emptyList()
                    meter.windows.ifEmpty { listOf(MoveByRules.allDay(DayOfWeek.entries.toSet())) }
                        .map { TimeLimit(hours, it) }
                }.distinct(),
                hydrantFeet = (from until to).count { foot -> cleared.any { foot >= it.first && foot < it.last } },
            )
        }
    }

    /** The stretches of one face, in feet from its corner, that hydrants take away. */
    private fun cleared(
        face: List<SignRow>,
        direction: Pair<Double, Double>?,
        end: Int,
        hydrants: List<Hydrant>,
    ): List<IntRange> {
        val (dx, dy) = direction ?: return emptyList()
        val post = placedWell(face).firstOrNull() ?: return emptyList()
        val x = post.x - dx * post.distanceFeet
        val y = post.y - dy * post.distanceFeet
        return hydrants.mapNotNull { hydrant ->
            val along = (hydrant.x - x) * dx + (hydrant.y - y) * dy
            val across = abs((hydrant.x - x) * dy - (hydrant.y - y) * dx)
            val at = along.roundToInt()
            if (across > CURB_FEET || at < -HYDRANT_FEET || at > end + HYDRANT_FEET) {
                null
            } else {
                at - HYDRANT_FEET..at + HYDRANT_FEET
            }
        }
    }

    private fun family(meaning: SignMeaning): Family = when (meaning) {
        is SignMeaning.Cleaning -> Family.CLEANING
        is SignMeaning.Meter -> Family.METER
        else -> Family.BAN
    }

    /** 1 toward growing distances, -1 toward the corner, 0 for both ways or unknown. */
    private fun pointing(arrow: String?, direction: Pair<Double, Double>?): Int {
        if (arrow.isNullOrBlank() || direction == null) return 0
        val (x, y) = direction
        val along = when (arrow.trim().uppercase().first()) {
            'E' -> x
            'W' -> -x
            'N' -> y
            'S' -> -y
            else -> 0.0
        }
        return if (along > 0.2) 1 else if (along < -0.2) -1 else 0
    }

    /**
     * Some rows carry a stand-in position, the same for posts at quite different distances. Those
     * rows are still signs, but say nothing about where the block is.
     */
    private fun placedWell(rows: List<SignRow>): List<SignRow> {
        val spread = rows.groupBy { it.x to it.y }.mapValues { (_, at) -> at.map { it.distanceFeet }.distinct().size }
        return rows.filter { spread.getValue(it.x to it.y) == 1 }
    }

    /** The unit vector in which distances grow along one face. */
    private fun direction(rows: List<SignRow>): Pair<Double, Double>? {
        val good = placedWell(rows)
        if (good.size < 2) return null
        val near = good.minBy { it.distanceFeet }
        val far = good.maxBy { it.distanceFeet }
        val dx = far.x - near.x
        val dy = far.y - near.y
        val length = hypot(dx, dy)
        return if (far.distanceFeet == near.distanceFeet || length < 1) null else dx / length to dy / length
    }

    private fun distanceTo(rows: List<SignRow>, point: Pair<Double, Double>): Double? {
        val good = placedWell(rows).ifEmpty { return null }
        val near = good.minBy { it.distanceFeet }
        val far = good.maxBy { it.distanceFeet }
        val dx = far.x - near.x
        val dy = far.y - near.y
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared == 0.0) {
            0.0
        } else {
            (((point.first - near.x) * dx + (point.second - near.y) * dy) / lengthSquared).coerceIn(0.0, 1.0)
        }
        return hypot(point.first - near.x - t * dx, point.second - near.y - t * dy)
    }

    private fun sideOf(letter: String): StreetSide? = when (letter) {
        "N" -> StreetSide.NORTH
        "S" -> StreetSide.SOUTH
        "E" -> StreetSide.EAST
        "W" -> StreetSide.WEST
        else -> null
    }

    /** "W 73rd St" and "WEST   73 STREET" are the same street. */
    fun streetKey(name: String): String {
        val words = name.uppercase(Locale.US).replace(".", "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val key = words.mapIndexed { i, word ->
            val ends = i == 0 || i == words.lastIndex
            when {
                ends && word in COMPASS -> COMPASS.getValue(word)
                i > 0 && word in KINDS -> KINDS.getValue(word)
                else -> word.replace(Regex("^(\\d+)(ST|ND|RD|TH)$"), "$1")
            }
        }.joinToString(" ")
        return if (key == "AVENUE OF THE AMERICAS") "6 AVENUE" else key
    }

    private val COMPASS = mapOf("N" to "NORTH", "S" to "SOUTH", "E" to "EAST", "W" to "WEST")
    private val KINDS = mapOf(
        "ST" to "STREET", "AV" to "AVENUE", "AVE" to "AVENUE", "BLVD" to "BOULEVARD", "RD" to "ROAD",
        "PL" to "PLACE", "DR" to "DRIVE", "LN" to "LANE", "PKWY" to "PARKWAY", "CT" to "COURT",
        "SQ" to "SQUARE", "TER" to "TERRACE",
    )

    /**
     * New York Long Island state plane (EPSG:2263), in US survey feet: the Lambert conformal conic
     * projection that the sign positions are given in.
     */
    fun statePlane(point: GeoPoint): Pair<Double, Double> {
        val a = 6378137.0
        val f = 1 / 298.257222101
        val e = sqrt(f * (2 - f))
        fun rad(degrees: Double) = degrees * PI / 180
        fun m(phi: Double) = cos(phi) / sqrt(1 - (e * sin(phi)).pow(2))
        fun t(phi: Double) = tan(PI / 4 - phi / 2) / ((1 - e * sin(phi)) / (1 + e * sin(phi))).pow(e / 2)
        val phi1 = rad(41.0 + 2.0 / 60)
        val phi2 = rad(40.0 + 40.0 / 60)
        val n = (ln(m(phi1)) - ln(m(phi2))) / (ln(t(phi1)) - ln(t(phi2)))
        val scale = m(phi1) / (n * t(phi1).pow(n))
        fun radius(phi: Double) = a * scale * t(phi).pow(n)
        val theta = n * rad(point.lng + 74.0)
        val rho = radius(rad(point.lat))
        val x = 300000.0 + rho * sin(theta)
        val y = radius(rad(40.0 + 10.0 / 60)) - rho * cos(theta)
        val feet = 3937.0 / 1200.0
        return abs(x * feet) to y * feet
    }
}
