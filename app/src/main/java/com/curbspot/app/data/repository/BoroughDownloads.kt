package com.curbspot.app.data.repository

import android.content.Context
import com.curbspot.app.domain.logic.SignRow
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the Settings screen shows for one borough. */
data class BoroughState(
    val savedAt: Instant? = null,
    val rows: Int = 0,
    val bytes: Long = 0,
    /** 0 to 1 while a download is running, otherwise null. */
    val progress: Float? = null,
    val error: String? = null,
    /** True when the city has published signs since [savedAt]. */
    val newerOnline: Boolean = false,
)

/**
 * Downloads a borough's parking signs from NYC Open Data and keeps them for [BoroughStore]. A
 * download runs here, not in a screen, so it carries on if the person leaves Settings; it stops if
 * Android closes the app, and the copy already on the phone is then left as it was.
 */
@Singleton
class BoroughDownloads @Inject constructor(
    @ApplicationContext context: Context,
    private val clock: Clock,
) {
    val store = BoroughStore(File(context.filesDir, "boroughs"))

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Borough, Job>()
    private val _states = MutableStateFlow(Borough.entries.associateWith { read(it) })
    val states: StateFlow<Map<Borough, BoroughState>> = _states.asStateFlow()

    private fun read(borough: Borough) = BoroughState(
        savedAt = store.savedAt(borough),
        rows = store.rowCount(borough),
        bytes = store.sizeBytes(borough),
    )

    private fun change(borough: Borough, edit: (BoroughState) -> BoroughState) =
        _states.update { it + (borough to edit(it.getValue(borough))) }

    @Synchronized
    fun download(borough: Borough) {
        if (jobs[borough]?.isActive == true) return
        change(borough) { it.copy(progress = 0f, error = null) }
        jobs[borough] = scope.launch {
            try {
                fetch(borough)
                change(borough) { read(borough).copy(newerOnline = false) }
            } catch (e: CancellationException) {
                change(borough) { it.copy(progress = null) }
                throw e
            } catch (e: IOException) {
                change(borough) { it.copy(progress = null, error = "Could not finish the download. Check your connection and try again.") }
            } catch (e: JSONException) {
                change(borough) { it.copy(progress = null, error = "The city's data was not in the form expected.") }
            }
        }
    }

    @Synchronized
    fun cancel(borough: Borough) {
        jobs[borough]?.cancel()
    }

    fun delete(borough: Borough) {
        cancel(borough)
        store.delete(borough)
        change(borough) { read(borough) }
    }

    /** Asks the city when its signs were last updated, and marks boroughs saved before then. */
    fun checkForNewerData() {
        scope.launch {
            val published = try {
                val view = JSONObject(OpenData.get("https://data.cityofnewyork.us/api/views/$SIGNS_DATASET.json"))
                Instant.ofEpochSecond(view.getLong("rowsUpdatedAt"))
            } catch (e: IOException) {
                return@launch
            } catch (e: JSONException) {
                return@launch
            }
            Borough.entries.forEach { borough ->
                val saved = store.savedAt(borough)
                change(borough) { it.copy(newerOnline = saved != null && published > saved) }
            }
        }
    }

    private suspend fun fetch(borough: Borough) {
        val where = URLEncoder.encode("borough='${borough.dataName}'", "UTF-8")
        val count = JSONArray(OpenData.get("$SIGNS_URL?%24select=count(*)&%24where=$where"))
            .getJSONObject(0).optString("count").toIntOrNull() ?: throw IOException("No count")
        if (count > MAX_ROWS) throw IOException("Too many signs to trust")
        val startedAt = clock.instant()
        val download = store.begin(borough)
        try {
            var offset = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val page = JSONArray(
                    OpenData.get(
                        "$SIGNS_URL?%24select=$FIELDS&%24order=%3Aid&%24limit=$PAGE_ROWS&%24offset=$offset&%24where=$where",
                        PAGE_TIMEOUT_MILLIS,
                    ),
                )
                download.add((0 until page.length()).mapNotNull { parse(page.getJSONObject(it)) })
                offset += PAGE_ROWS
                change(borough) { it.copy(progress = (offset.toFloat() / count).coerceAtMost(0.99f)) }
                if (page.length() < PAGE_ROWS) break
                if (offset > MAX_ROWS) throw IOException("Too many signs to trust")
            }
            // Stamped when it began: signs published while it ran may be missing from it.
            download.finish(startedAt)
        } catch (e: Throwable) {
            download.abort()
            throw e
        }
    }

    private fun parse(row: JSONObject): SignRow? {
        val distance = row.optString("distance_from_intersection").toDoubleOrNull()?.roundToInt() ?: return null
        val x = row.optString("sign_x_coord").toDoubleOrNull() ?: return null
        val y = row.optString("sign_y_coord").toDoubleOrNull() ?: return null
        return SignRow(
            onStreet = row.optString("on_street"),
            fromStreet = row.optString("from_street"),
            toStreet = row.optString("to_street"),
            side = row.optString("side_of_street"),
            description = row.optString("sign_description"),
            arrow = row.optString("arrow_direction").ifBlank { null },
            distanceFeet = distance,
            x = x,
            y = y,
        )
    }

    private companion object {
        const val SIGNS_DATASET = "nfid-uabd"
        const val SIGNS_URL = "https://data.cityofnewyork.us/resource/$SIGNS_DATASET.json"
        const val FIELDS = "on_street,from_street,to_street,side_of_street,sign_description," +
            "arrow_direction,distance_from_intersection,sign_x_coord,sign_y_coord"
        const val PAGE_ROWS = 4000
        const val MAX_ROWS = 300_000
        const val PAGE_TIMEOUT_MILLIS = 40_000
    }
}
