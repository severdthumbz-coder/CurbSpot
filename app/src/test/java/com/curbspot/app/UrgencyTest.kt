package com.curbspot.app

import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.logic.Urgency
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class UrgencyTest {

    private val now = Instant.parse("2026-12-16T23:52:00Z")

    @Test
    fun `a limit hours away is information, not an alarm`() {
        assertEquals(Urgency.INFO, MoveByRules.urgency(now.plus(Duration.ofHours(7)), now))
        assertEquals(Urgency.INFO, MoveByRules.urgency(now.plus(Duration.ofMinutes(61)), now))
    }

    @Test
    fun `within the hour it is a warning`() {
        assertEquals(Urgency.SOON, MoveByRules.urgency(now.plus(Duration.ofMinutes(60)), now))
        assertEquals(Urgency.SOON, MoveByRules.urgency(now.plusSeconds(1), now))
    }

    @Test
    fun `red only once the limit has arrived`() {
        assertEquals(Urgency.NOW, MoveByRules.urgency(now, now))
        assertEquals(Urgency.NOW, MoveByRules.urgency(now.minus(Duration.ofMinutes(5)), now))
    }
}
