package com.curbspot.app

import com.curbspot.app.domain.logic.Cities
import com.curbspot.app.domain.logic.PlaceLabel
import com.curbspot.app.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CitiesTest {
    @Test fun `Crystal City is in Washington, not New York`() {
        assertEquals("dc", Cities.nearest(GeoPoint(38.8570, -77.0500))?.id)
    }

    @Test fun `a point in the middle of nowhere belongs to no city`() {
        assertNull(Cities.nearest(GeoPoint(45.0, -100.0)))
    }

    @Test fun `each listed city is its own nearest city`() {
        Cities.all.forEach { assertEquals(it.id, Cities.nearest(it.center)?.id) }
    }

    @Test fun `zones come from the city`() {
        assertEquals("America/Chicago", Cities.zoneId("chi"))
        assertEquals("America/New_York", Cities.zoneId("dc"))
    }

    @Test fun `a typed street address is not repeated`() {
        val line = "238 Pulaski St, Brooklyn, NY 11206, USA"
        assertEquals("238 Pulaski St, Brooklyn, NY 11206", PlaceLabel.make("238 Pulaski Street, Brooklyn, NY 11206", line, true))
    }

    @Test fun `a named place keeps its name`() {
        assertEquals("Starbucks, 1 Main St, Reno, NV", PlaceLabel.make("Starbucks", "1 Main St, Reno, NV, USA", false))
        assertEquals("Central Park, New York, NY", PlaceLabel.make("Central Park", "Central Park, New York, NY, USA", false))
    }

    @Test fun `no address line falls back to what was typed`() {
        assertEquals("JFK", PlaceLabel.make(" JFK ", null, false))
    }
}
