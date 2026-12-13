package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.repository.LocationRepository
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull

object LocationSampling {
    const val PARKING_WINDOW_MILLIS = 8_000L
    const val SEARCH_WINDOW_MILLIS = 5_000L

    /** The more accurate fix wins; on a tie the newer one does. */
    fun better(current: LocationFix?, next: LocationFix): LocationFix =
        if (current == null ||
            (next.accuracyMeters ?: Float.MAX_VALUE) <= (current.accuracyMeters ?: Float.MAX_VALUE)
        ) {
            next
        } else {
            current
        }
}

/**
 * Listens for [windowMillis] and returns the most accurate fix heard. [onBest] reports progress.
 * Falls back to a single request if nothing arrived in the window.
 */
suspend fun LocationRepository.bestFix(
    windowMillis: Long,
    onBest: (LocationFix) -> Unit = {},
): LocationFix? {
    var best: LocationFix? = null
    withTimeoutOrNull(windowMillis) {
        updates().collect { fix ->
            val chosen = LocationSampling.better(best, fix)
            best = chosen
            onBest(chosen)
        }
    }
    return best ?: current()
}
