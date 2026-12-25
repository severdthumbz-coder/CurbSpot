package com.curbspot.app.data.repository

import android.content.Context
import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.CurbRules
import com.curbspot.app.data.source.CurbRulesSource
import com.curbspot.app.data.source.mock.MockCurbRulesSource
import com.curbspot.app.domain.logic.Hydrant
import com.curbspot.app.domain.logic.NycCurb
import com.curbspot.app.domain.logic.Paging
import com.curbspot.app.domain.logic.SuspensionCalendar
import com.curbspot.app.domain.logic.SignRow
import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.GeoPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/**
 * Real curb rules for New York from "Parking Regulation Locations and Signs" (NYC DOT, on NYC Open
 * Data). Elsewhere, and wherever no signs can be matched to a block, the rules are made up.
 */
@Singleton
class NycCurbRules @Inject constructor(
    private val mock: MockCurbRulesSource,
    private val suspensions: SuspensionFeed,
    private val boroughs: BoroughDownloads,
    private val clock: Clock,
    @ApplicationContext context: Context,
) : CurbRulesSource {

    private val cache = ConcurrentHashMap<String, CurbDownload>()
    private val store = SignStore(File(context.filesDir, "signs"))

    override suspend fun rules(block: BlockGeometry): CurbRules {
        if (block.cityId != "nyc") return mock.rules(block)
        val found = signsAround(block) ?: return mock.rules(block)
        val posted = NycCurb.read(found.rows, block.streetName, block.location, found.hydrants.orEmpty())
            ?: return mock.rules(block)
        val alternateSide = posted.stretches
            .flatMap { stretch -> stretch.cleaning.map { AlternateSideRule(stretch.side, it) } }
            .distinct()
        return CurbRules(
            alternateSide = alternateSide,
            restrictions = emptyList(),
            signs = posted.signs,
            schoolParking = emptyList(),
            publicParking = null,
            stretches = posted.stretches,
            hydrants = found.hydrants?.map { it.point },
        )
    }

    /** NYC DOT's published holidays, plus whatever the 311 feed has announced. */
    override suspend fun suspendedDates(cityId: String): Set<LocalDate> {
        if (cityId != "nyc") return mock.suspendedDates(cityId)
        // Years with no published calendar here fall back to the fixed holidays.
        val fixed = mock.suspendedDates(cityId).filter { it.year !in SuspensionCalendar.years }
        return SuspensionCalendar.years.flatMapTo(fixed.toMutableSet()) { SuspensionCalendar.nyc(it) } +
            suspensions.dates()
    }

    private suspend fun signsAround(block: BlockGeometry): CurbDownload? {
        val (x, y) = NycCurb.statePlane(block.location)
        // Squares of about 250 ft share one download, which reaches well past the square.
        val cellX = (x / CELL_FEET).roundToInt() * CELL_FEET
        val cellY = (y / CELL_FEET).roundToInt() * CELL_FEET
        val key = "$cellX|$cellY"
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            val now = clock.instant()
            // A copy without hydrants is used for a few minutes, so a hydrant outage does not
            // download every sign again on each lookup.
            val saved = store.load(cellX, cellY, now, FRESH)?.takeIf {
                it.hydrants != null || Duration.between(it.savedAt, now) < HYDRANT_RETRY
            }
            // A downloaded borough answers without the network while it is recent enough.
            val local = boroughs.store.signsAround(cellX.toDouble(), cellY.toDouble(), REACH_FEET.toDouble())
            val recentLocal = local?.takeIf { Duration.between(it.savedAt, now) <= LOCAL_FRESH }
            val found = recentLocal?.let { CurbDownload(it.rows, hydrantsOrNull(block.location, now), it.savedAt) }
                ?: saved ?: fetch(block.location, cellX, cellY)
                // An old download still beats nothing when the signal is gone.
                ?: local?.let { CurbDownload(it.rows, hydrantsOrNull(block.location, now), it.savedAt) }
                // With no signal, an older copy or a neighbouring square still covers the block.
                ?: store.load(cellX, cellY, now, KEPT, NEIGHBOUR_FEET)
            found?.also {
                if (it.hydrants != null) {
                    if (cache.size > 60) cache.clear()
                    cache[key] = it
                }
            }
        }
    }

    private fun fetch(point: GeoPoint, x: Int, y: Int): CurbDownload? {
        val rows = try {
            download(x, y)
        } catch (e: IOException) {
            return null
        } catch (e: JSONException) {
            return null
        }
        val hydrants = try {
            hydrants(point)
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
        return CurbDownload(rows, hydrants, clock.instant()).also { store.save(x, y, it) }
    }

    @Volatile private var hydrantsDownUntil: Instant = Instant.MIN

    /** Hydrants, or null if they cannot be reached; once they cannot, it does not try again for a while. */
    private fun hydrantsOrNull(point: GeoPoint, now: Instant): List<Hydrant>? {
        if (now < hydrantsDownUntil) return null
        return try {
            hydrants(point)
        } catch (e: IOException) {
            hydrantsDownUntil = now.plus(HYDRANT_RETRY)
            null
        } catch (e: JSONException) {
            null
        }
    }

    private fun hydrants(point: GeoPoint): List<Hydrant> {
        val where = "within_circle(the_geom,${point.lat},${point.lng},$HYDRANT_METERS)"
        val rows = JSONArray(
            get(
                "https://data.cityofnewyork.us/resource/5bgh-vtsn.json?%24select=point_x,point_y,latitude,longitude" +
                    "&%24limit=500&%24where=" + URLEncoder.encode(where, "UTF-8"),
            ),
        )
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            val x = row.optString("point_x").toDoubleOrNull() ?: return@mapNotNull null
            val y = row.optString("point_y").toDoubleOrNull() ?: return@mapNotNull null
            val lat = row.optString("latitude").toDoubleOrNull() ?: return@mapNotNull null
            val lng = row.optString("longitude").toDoubleOrNull() ?: return@mapNotNull null
            Hydrant(x, y, GeoPoint(lat, lng))
        }
    }

    private fun get(address: String): String = OpenData.get(address)

    private fun download(x: Int, y: Int): List<SignRow> {
        val fields = "on_street,from_street,to_street,side_of_street,sign_description," +
            "arrow_direction,distance_from_intersection,sign_x_coord,sign_y_coord"
        val where = "sign_x_coord between ${x - REACH_FEET} and ${x + REACH_FEET}" +
            " AND sign_y_coord between ${y - REACH_FEET} and ${y + REACH_FEET}"
        // Read in pages, in a fixed order. One capped request would cut a crowded square short
        // without saying so, and the rules read from it would look complete.
        val rows = Paging.all(PAGE_ROWS, MAX_ROWS) { offset ->
            val page = JSONArray(
                get(
                    "https://data.cityofnewyork.us/resource/nfid-uabd.json?%24select=$fields" +
                        "&%24order=%3Aid&%24limit=$PAGE_ROWS&%24offset=$offset" +
                        "&%24where=" + URLEncoder.encode(where, "UTF-8"),
                ),
            )
            (0 until page.length()).map { page.getJSONObject(it) }
        } ?: throw IOException("Too many signs to trust")
        return rows.mapNotNull { row ->
            SignRow(
                onStreet = row.optString("on_street"),
                fromStreet = row.optString("from_street"),
                toStreet = row.optString("to_street"),
                side = row.optString("side_of_street"),
                description = row.optString("sign_description"),
                arrow = row.optString("arrow_direction").ifBlank { null },
                distanceFeet = row.optString("distance_from_intersection").toDoubleOrNull()?.roundToInt()
                    ?: return@mapNotNull null,
                x = row.optString("sign_x_coord").toDoubleOrNull() ?: return@mapNotNull null,
                y = row.optString("sign_y_coord").toDoubleOrNull() ?: return@mapNotNull null,
            )
        }
    }

    private companion object {
        const val CELL_FEET = 250
        const val REACH_FEET = 1000
        const val NEIGHBOUR_FEET = 500
        const val HYDRANT_METERS = 250
        const val PAGE_ROWS = 4000
        const val MAX_ROWS = 20000
        val HYDRANT_RETRY: Duration = Duration.ofMinutes(10)
        val FRESH: Duration = Duration.ofDays(7)
        val LOCAL_FRESH: Duration = Duration.ofDays(30)
        val KEPT: Duration = Duration.ofDays(90)
    }
}
