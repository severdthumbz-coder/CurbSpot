package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.ParkingSession
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The words sent to another person about where the car is. */
object ShareMessage {
    private val time = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.US)

    /** Times are given in the city's local time, whatever the phone is set to. */
    fun parked(session: ParkingSession): String {
        val zone = ZoneId.of(session.timeZoneId)
        val lead = if (session.isActive) "My car is parked at" else "I parked at"
        val side = session.side?.let { " (${it.label.lowercase()})" }.orEmpty()
        val point = String.format(Locale.US, "%.6f,%.6f", session.location.lat, session.location.lng)
        return buildList {
            add("$lead ${session.address}$side")
            add("https://www.google.com/maps/search/?api=1&query=$point")
            add("Parked ${session.startedAt.atZone(zone).format(time)}")
            if (session.isActive) add("Expected until ${session.expectedEndAt.atZone(zone).format(time)}")
            if (session.note.isNotBlank()) add("Note: ${session.note.trim()}")
        }.joinToString("\n")
    }
}
