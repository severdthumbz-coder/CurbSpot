package com.curbspot.app.data.repository

import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.CurbRules
import com.curbspot.app.data.source.CurbRulesSource
import com.curbspot.app.data.source.mock.MockCurbRulesSource
import com.curbspot.app.domain.logic.NycCurb
import com.curbspot.app.domain.logic.SignRow
import com.curbspot.app.domain.model.AlternateSideRule
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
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
class NycCurbRules @Inject constructor(private val mock: MockCurbRulesSource) : CurbRulesSource {

    private val cache = ConcurrentHashMap<String, List<SignRow>>()

    override suspend fun rules(block: BlockGeometry): CurbRules {
        if (block.cityId != "nyc") return mock.rules(block)
        val rows = signsAround(block) ?: return mock.rules(block)
        val posted = NycCurb.read(rows, block.streetName, block.location) ?: return mock.rules(block)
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
        )
    }

    /** The city's suspension calendar is not connected; these are fixed holidays only. */
    override suspend fun suspendedDates(cityId: String): Set<LocalDate> = mock.suspendedDates(cityId)

    private suspend fun signsAround(block: BlockGeometry): List<SignRow>? {
        val (x, y) = NycCurb.statePlane(block.location)
        // Squares of about 250 ft share one download, which reaches well past the square.
        val cellX = (x / CELL_FEET).roundToInt() * CELL_FEET
        val cellY = (y / CELL_FEET).roundToInt() * CELL_FEET
        val key = "$cellX|$cellY"
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                download(cellX, cellY).also {
                    if (cache.size > 60) cache.clear()
                    cache[key] = it
                }
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
        }
    }

    private fun download(x: Int, y: Int): List<SignRow> {
        val fields = "on_street,from_street,to_street,side_of_street,sign_description," +
            "arrow_direction,distance_from_intersection,sign_x_coord,sign_y_coord"
        val where = "sign_x_coord between ${x - REACH_FEET} and ${x + REACH_FEET}" +
            " AND sign_y_coord between ${y - REACH_FEET} and ${y + REACH_FEET}"
        val url = URL(
            "https://data.cityofnewyork.us/resource/nfid-uabd.json?%24select=$fields" +
                "&%24limit=8000&%24where=" + URLEncoder.encode(where, "UTF-8"),
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 10_000
        val body = try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("NYC Open Data answered ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val rows = JSONArray(body)
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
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
    }
}
