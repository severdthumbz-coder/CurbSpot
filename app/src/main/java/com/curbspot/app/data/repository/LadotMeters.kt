package com.curbspot.app.data.repository

import com.curbspot.app.domain.logic.LiveMeters
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.MeterReading
import com.curbspot.app.domain.model.MeterSpace
import com.curbspot.app.domain.repository.LiveParkingRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/**
 * Real data: parking meter sensors of the Los Angeles Department of Transportation, on
 * data.lacity.org. It covers metered spaces with sensors only. The inventory dataset gives where
 * each space is; the occupancy dataset gives its last known state, with times in UTC.
 */
@Singleton
class LadotMeters @Inject constructor(private val clock: Clock) : LiveParkingRepository {

    private val inventory = ConcurrentHashMap<String, List<MeterSpace>>()

    override suspend fun around(cityId: String, point: GeoPoint): LiveParking {
        if (cityId != "la" || point.lat !in 33.70..34.35 || point.lng !in -118.68..-118.15) {
            return LiveParking.NotCovered
        }
        return withContext(Dispatchers.IO) {
            try {
                val spaces = spacesAround(point)
                val readings = spaces.map { it.id }.chunked(IDS_PER_REQUEST).flatMap(::readings)
                val now = clock.instant()
                LiveParking.Loaded(LiveMeters.summarize(spaces, readings, point, now), now)
            } catch (e: IOException) {
                LiveParking.Unavailable
            } catch (e: JSONException) {
                LiveParking.Unavailable
            }
        }
    }

    /** Where meters are changes rarely, so it is asked once for each place. */
    private fun spacesAround(point: GeoPoint): List<MeterSpace> {
        // About 100 m squares. The search circle is wider than what a square can shift it by.
        val key = String.format(Locale.US, "%.3f|%.3f", point.lat, point.lng)
        inventory[key]?.let { return it }
        val rows = get(
            INVENTORY,
            "\$select" to "spaceid,blockface,raterange,timelimit,latlng",
            "\$where" to "within_circle(latlng,${point.lat},${point.lng},$RADIUS_METERS)",
            "\$limit" to "1000",
        )
        val spaces = (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            val at = row.optJSONObject("latlng") ?: return@mapNotNull null
            val lat = at.optString("latitude").toDoubleOrNull() ?: return@mapNotNull null
            val lng = at.optString("longitude").toDoubleOrNull() ?: return@mapNotNull null
            MeterSpace(
                id = row.getString("spaceid"),
                block = row.optString("blockface").ifBlank { return@mapNotNull null },
                location = GeoPoint(lat, lng),
                rate = row.optString("raterange").ifBlank { null },
                timeLimit = row.optString("timelimit").ifBlank { null },
            )
        }
        if (inventory.size > 100) inventory.clear()
        inventory[key] = spaces
        return spaces
    }

    private fun readings(ids: List<String>): List<MeterReading> {
        val list = ids.joinToString(",") { "'" + it.replace("'", "''") + "'" }
        val rows = get(OCCUPANCY, "\$where" to "spaceid in($list)", "\$limit" to ids.size.toString())
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            val vacant = when (row.optString("occupancystate")) {
                "VACANT" -> true
                "OCCUPIED" -> false
                else -> return@mapNotNull null
            }
            val changedAt = try {
                LocalDateTime.parse(row.optString("eventtime")).toInstant(ZoneOffset.UTC)
            } catch (e: DateTimeParseException) {
                return@mapNotNull null
            }
            MeterReading(row.getString("spaceid"), vacant, changedAt)
        }
    }

    private fun get(dataset: String, vararg query: Pair<String, String>): JSONArray {
        val text = query.joinToString("&") { (name, value) ->
            URLEncoder.encode(name, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }
        val connection = URL("https://data.lacity.org/resource/$dataset.json?$text")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("LA Open Data answered ${connection.responseCode}")
            }
            return JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val INVENTORY = "s49e-q6j2"
        const val OCCUPANCY = "e7h6-4a3e"
        const val RADIUS_METERS = 300

        /** Keeps the address of a request to a few thousand characters. */
        const val IDS_PER_REQUEST = 150
    }
}
