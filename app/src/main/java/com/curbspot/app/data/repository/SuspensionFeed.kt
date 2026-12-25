package com.curbspot.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/**
 * Suspensions announced day by day, such as for snow, from the NYC 311 public calendar. It needs a
 * free key from api-portal.nyc.gov, entered in Settings (or built in from local.properties as
 * NYC_311_API_KEY). Without one this returns nothing and only the published holiday calendar applies.
 */
@Singleton
class SuspensionFeed @Inject constructor(
    @ApplicationContext context: Context,
    private val clock: Clock,
    private val keys: Nyc311Key,
) {
    private val file = File(context.filesDir, "suspensions.txt")
    private val lock = Mutex()
    private var fetchedAt = Instant.EPOCH
    private var failedAt = Instant.EPOCH
    private var dates: Set<LocalDate> = emptySet()
    private var loaded = false
    private var usedKey = ""

    suspend fun dates(): Set<LocalDate> {
        if (!keys.available()) return emptySet()
        return lock.withLock {
            withContext(Dispatchers.IO) {
                if (!loaded) restore()
                // A new key deserves a try now, not after an earlier failure's wait.
                val key = keys.current()
                if (key != usedKey) {
                    if (usedKey.isNotEmpty()) {
                        fetchedAt = Instant.EPOCH
                        failedAt = Instant.EPOCH
                    }
                    usedKey = key
                }
                val now = clock.instant()
                if (Duration.between(fetchedAt, now) > FRESH && Duration.between(failedAt, now) > RETRY) {
                    try {
                        dates = download(now)
                        fetchedAt = now
                        file.writeText((listOf(now.toEpochMilli().toString()) + dates).joinToString("\n"))
                    } catch (e: IOException) {
                        failedAt = now
                    } catch (e: JSONException) {
                        failedAt = now
                    } catch (e: RuntimeException) {
                        failedAt = now
                    }
                }
                dates
            }
        }
    }

    private fun restore() {
        loaded = true
        try {
            val lines = file.readLines()
            fetchedAt = Instant.ofEpochMilli(lines.first().toLong())
            dates = lines.drop(1).map(LocalDate::parse).toSet()
        } catch (e: IOException) {
            // Nothing saved yet.
        } catch (e: RuntimeException) {
            fetchedAt = Instant.EPOCH
        }
    }

    private fun download(now: Instant): Set<LocalDate> {
        val today = now.atZone(ZoneId.of("America/New_York")).toLocalDate()
        val url = URL(
            "https://api.nyc.gov/public/api/GetCalendar?fromdate=${today.minusDays(1)}&todate=${today.plusDays(60)}",
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 4_000
        connection.readTimeout = 5_000
        connection.setRequestProperty("Ocp-Apim-Subscription-Key", keys.current())
        val body = try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("NYC 311 answered ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val days = JSONObject(body).getJSONArray("days")
        val suspended = mutableSetOf<LocalDate>()
        for (i in 0 until days.length()) {
            val day = days.getJSONObject(i)
            val items = day.getJSONArray("items")
            for (j in 0 until items.length()) {
                val item = items.getJSONObject(j)
                if (item.optString("type") == "Alternate Side Parking" &&
                    item.optString("status").equals("SUSPENDED", ignoreCase = true)
                ) {
                    suspended += LocalDate.parse(day.getString("today_id"), DateTimeFormatter.BASIC_ISO_DATE)
                }
            }
        }
        return suspended
    }

    private companion object {
        val FRESH: Duration = Duration.ofHours(2)
        val RETRY: Duration = Duration.ofMinutes(10)
    }
}
