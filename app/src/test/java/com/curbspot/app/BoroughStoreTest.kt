package com.curbspot.app

import com.curbspot.app.data.repository.Borough
import com.curbspot.app.data.repository.BoroughStore
import com.curbspot.app.domain.logic.SignGrid
import com.curbspot.app.domain.logic.SignRow
import java.io.File
import java.nio.file.Files
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BoroughStoreTest {
    private fun sign(x: Double, y: Double, text: String = "NO PARKING\tMON") =
        SignRow("Pulaski St", "Marcy Ave", "Tompkins Ave", "N", text, "W", 40, x, y)

    private fun store(): BoroughStore = BoroughStore(Files.createTempDirectory("boroughs").toFile())

    @Test fun `a sign survives being written and read back, tabs and all`() {
        val row = sign(1_000_000.5, 190_000.25)
        val back = SignGrid.decode(SignGrid.encode(row))!!
        assertEquals(row.copy(description = "NO PARKING MON"), back)
        assertNull(SignGrid.decode("not\ta\tsign"))
    }

    @Test fun `squares around a point cover its box and nothing more`() {
        val squares = SignGrid.around(3_999.0, 100.0, 1_000.0)
        assertEquals(setOf(1 to -1, 1 to 0, 2 to -1, 2 to 0), squares.toSet())
    }

    @Test fun `a downloaded borough answers for the signs near a point`() {
        val store = store()
        val download = store.begin(Borough.BROOKLYN)
        download.add(listOf(sign(1_000_100.0, 190_100.0), sign(1_000_900.0, 190_900.0), sign(1_030_000.0, 190_000.0)))
        download.add(listOf(sign(998_500.0, 189_000.0)))
        download.finish(Instant.parse("2026-12-20T12:00:00Z"))

        assertEquals(4, store.rowCount(Borough.BROOKLYN))
        assertEquals(Instant.parse("2026-12-20T12:00:00Z"), store.savedAt(Borough.BROOKLYN))
        val near = store.signsAround(1_000_000.0, 190_000.0, 1_000.0)!!
        // The one 30,000 ft away and the one 1,500 ft away are left out.
        assertEquals(2, near.rows.size)
        assertNull(store.signsAround(500_000.0, 100_000.0, 1_000.0))
        assertNull(store.savedAt(Borough.QUEENS))
    }

    @Test fun `an interrupted download leaves the earlier copy alone`() {
        val store = store()
        val first = store.begin(Borough.BRONX)
        first.add(listOf(sign(1_010_000.0, 250_000.0)))
        first.finish(Instant.parse("2026-11-01T00:00:00Z"))

        val second = store.begin(Borough.BRONX)
        second.add(listOf(sign(1_010_000.0, 250_000.0), sign(1_010_100.0, 250_100.0)))
        second.abort()

        assertEquals(1, store.rowCount(Borough.BRONX))
        assertEquals(1, store.signsAround(1_010_000.0, 250_000.0, 500.0)!!.rows.size)
    }

    @Test fun `a new download replaces the old and deleting removes it`() {
        val store = store()
        store.begin(Borough.MANHATTAN).apply {
            add(listOf(sign(990_000.0, 200_000.0)))
            finish(Instant.parse("2026-10-01T00:00:00Z"))
        }
        store.begin(Borough.MANHATTAN).apply {
            add(listOf(sign(990_000.0, 200_000.0), sign(990_050.0, 200_050.0)))
            finish(Instant.parse("2026-12-01T00:00:00Z"))
        }
        assertEquals(2, store.rowCount(Borough.MANHATTAN))
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), store.savedAt(Borough.MANHATTAN))
        assertNotNull(store.signsAround(990_000.0, 200_000.0, 500.0))
        store.delete(Borough.MANHATTAN)
        assertNull(store.savedAt(Borough.MANHATTAN))
        assertNull(store.signsAround(990_000.0, 200_000.0, 500.0))
    }
}
