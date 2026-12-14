package com.curbspot.app

import com.curbspot.app.domain.logic.LiveMeters
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.MeterReading
import com.curbspot.app.domain.model.MeterSpace
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveMetersTest {

    private val now = Instant.parse("2026-12-14T05:00:00Z")
    private val here = GeoPoint(34.0467, -118.2516)

    private fun space(id: String, block: String, north: Double = 0.0) =
        MeterSpace(id, block, GeoPoint(here.lat + north, here.lng), "\$2.00", "2HR")

    private fun reading(id: String, vacant: Boolean, hoursAgo: Long = 1) =
        MeterReading(id, vacant, now.minus(Duration.ofHours(hoursAgo)))

    @Test
    fun `spaces are counted by block, nearest first`() {
        val blocks = LiveMeters.summarize(
            spaces = listOf(
                space("A1", "801 WALL ST", north = 0.002),
                space("B1", "500 28TH ST"),
                space("B2", "500 28TH ST"),
            ),
            readings = listOf(reading("A1", true), reading("B1", false), reading("B2", true)),
            around = here,
            now = now,
        )
        assertEquals(listOf("500 28th St", "801 Wall St"), blocks.map { it.name })
        assertEquals(1, blocks[0].vacant)
        assertEquals(2, blocks[0].reporting)
        assertEquals("2HR", blocks[0].timeLimit)
    }

    @Test
    fun `old readings and spaces without a sensor are left out`() {
        val blocks = LiveMeters.summarize(
            spaces = listOf(space("A1", "1 MAIN ST"), space("A2", "1 MAIN ST"), space("A3", "2 MAIN ST")),
            readings = listOf(reading("A1", true), reading("A2", true, hoursAgo = 25)),
            around = here,
            now = now,
        )
        assertEquals(listOf("1 Main St"), blocks.map { it.name })
        assertEquals(1, blocks.single().reporting)
    }

    @Test
    fun `the newest reading of a space wins`() {
        val blocks = LiveMeters.summarize(
            listOf(space("A1", "1 MAIN ST")),
            listOf(reading("A1", true, hoursAgo = 3), reading("A1", false, hoursAgo = 1)),
            here,
            now,
        )
        assertEquals(0, blocks.single().vacant)
    }

    @Test
    fun `an alert speaks only of what was observed`() {
        val taken = LiveMeters.summarize(
            listOf(space("A1", "1 MAIN ST")), listOf(reading("A1", false)), here, now,
        )
        val open = LiveMeters.summarize(
            listOf(space("A1", "1 MAIN ST")), listOf(reading("A1", true)), here, now,
        )
        assertEquals(
            "Live sensors: 1 vacant metered space nearby, 1 at 1 Main St.",
            LiveMeters.announcement(LiveParking.Loaded(open, now)),
        )
        assertEquals(
            "Live sensors: no vacant metered spaces nearby.",
            LiveMeters.announcement(LiveParking.Loaded(taken, now)),
        )
        assertNull(LiveMeters.announcement(LiveParking.Loaded(emptyList(), now)))
        assertNull(LiveMeters.announcement(LiveParking.Unavailable))
        assertNull(LiveMeters.announcement(LiveParking.NotCovered))
    }
}
