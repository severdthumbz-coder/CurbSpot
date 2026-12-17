package com.curbspot.app

import com.curbspot.app.domain.logic.Paging
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PagingTest {

    private fun source(total: Int, calls: MutableList<Int>): (Int) -> List<Int> = { offset ->
        calls += offset
        (offset until minOf(offset + 4000, total)).toList()
    }

    @Test
    fun `a list longer than one page is read to the end`() {
        val calls = mutableListOf<Int>()
        val rows = Paging.all(4000, 20000, source(8010, calls))!!
        assertEquals(8010, rows.size)
        assertEquals(listOf(0, 4000, 8000), calls)
    }

    @Test
    fun `a short list takes one request`() {
        val calls = mutableListOf<Int>()
        assertEquals(120, Paging.all(4000, 20000, source(120, calls))!!.size)
        assertEquals(listOf(0), calls)
    }

    @Test
    fun `a list that exactly fills a page asks for one more`() {
        val calls = mutableListOf<Int>()
        assertEquals(4000, Paging.all(4000, 20000, source(4000, calls))!!.size)
        assertEquals(listOf(0, 4000), calls)
    }

    @Test
    fun `a list that never ends is refused rather than cut short`() {
        val calls = mutableListOf<Int>()
        assertNull(Paging.all(4000, 12000, source(1_000_000, calls)))
        assertEquals(listOf(0, 4000, 8000), calls)
    }
}
