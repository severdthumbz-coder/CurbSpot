package com.curbspot.app.data.repository

import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.StreetLine
import com.curbspot.app.domain.model.ParkedPlace
import com.curbspot.app.domain.logic.StreetSnap
import com.curbspot.app.domain.logic.TrafficArrows
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.OneWayStreet
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/**
 * Real data: traffic direction from the NYC Street Centerline on NYC Open Data. It covers New York
 * City only. TRAFDIR is FT or TF for one-way, along or against the order of a segment's points.
 */
@Singleton
class NycTrafficDirections @Inject constructor() : TrafficDirectionRepository {

    private val cache = ConcurrentHashMap<String, List<OneWayStreet>>()
    private val lineCache = ConcurrentHashMap<String, List<StreetLine>>()

    override suspend fun oneWayStreets(center: GeoPoint, radiusMeters: Int): List<OneWayStreet> {
        if (!covers(center)) return emptyList()
        // About 100 m squares, so small map movements reuse the answer.
        val key = String.format(Locale.US, "%.3f|%.3f|%d", center.lat, center.lng, radiusMeters)
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                parse(download(center, radiusMeters, ONE_WAY)).also {
                    if (cache.size > 200) cache.clear()
                    cache[key] = it
                }
            } catch (e: IOException) {
                emptyList()
            } catch (e: JSONException) {
                emptyList()
            }
        }
    }

    override suspend fun curbPoint(point: GeoPoint, axis: Double?): GeoPoint? {
        if (!covers(point)) return null
        return withContext(Dispatchers.IO) {
            try {
                val lines = rows(download(point, SNAP_METERS, ALL_ROADS)).map { it.second }
                StreetSnap.nearestPoint(point, lines, axis, SNAP_METERS.toDouble())
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
        }
    }

    override suspend fun parkedPlace(point: GeoPoint, heading: Double, side: StreetSide?): ParkedPlace? {
        if (!covers(point)) return null
        // About 10 m squares: the answer only changes from one block to another.
        val key = String.format(Locale.US, "%.4f|%.4f", point.lat, point.lng)
        val lines = lineCache[key] ?: withContext(Dispatchers.IO) {
            try {
                // Two-way streets count here too; only their line matters, not their direction.
                rows(download(point, SNAP_METERS, ALL_ROADS)).map { StreetLine(it.second, it.third) }.also {
                    if (lineCache.size > 200) lineCache.clear()
                    lineCache[key] = it
                }
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
        } ?: return null
        return TrafficArrows.parkedPlace(point, heading, side, lines)
    }

    private fun covers(point: GeoPoint) = point.lat in 40.47..40.93 && point.lng in -74.27..-73.68

    private fun download(center: GeoPoint, radiusMeters: Int, directions: String): String {
        val where = "within_circle(the_geom,${center.lat},${center.lng},$radiusMeters)" +
            " AND trafdir in($directions)"
        val url = URL(
            "https://data.cityofnewyork.us/resource/inkn-q76z.json" +
                "?%24select=trafdir,streetwidth,the_geom&%24limit=400&%24where=" + URLEncoder.encode(where, "UTF-8"),
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("NYC Open Data answered ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(body: String): List<OneWayStreet> = rows(body).mapNotNull { (code, points, _) ->
        TrafficArrows.travelPath(points, code)?.let(::OneWayStreet)
    }

    /** Each line of each street, with its traffic direction code and width in feet. */
    private fun rows(body: String): List<Triple<String, List<GeoPoint>, Double?>> {
        val rows = JSONArray(body)
        val result = mutableListOf<Triple<String, List<GeoPoint>, Double?>>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val lines = row.getJSONObject("the_geom").getJSONArray("coordinates")
            for (j in 0 until lines.length()) {
                val line = lines.getJSONArray(j)
                val points = List(line.length()) { k ->
                    val pair = line.getJSONArray(k)
                    GeoPoint(pair.getDouble(1), pair.getDouble(0))
                }
                result += Triple(row.getString("trafdir"), points, row.optString("streetwidth").toDoubleOrNull())
            }
        }
        return result
    }

    private companion object {
        const val SNAP_METERS = 60
        const val ONE_WAY = "'FT','TF'"

        /** Leaves out paths with no vehicle traffic. */
        const val ALL_ROADS = "'FT','TF','TW'"
    }
}
