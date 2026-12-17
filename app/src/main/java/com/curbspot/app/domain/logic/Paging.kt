package com.curbspot.app.domain.logic

/** Reads a long list a page at a time, so a limit on one request cannot quietly cut the list short. */
object Paging {
    /**
     * Calls [fetch] with 0, [pageSize], 2 * [pageSize] ... until a page comes back short.
     * Returns null if the list is still going at [maxRows]: a list that long is not to be trusted.
     */
    fun <T> all(pageSize: Int, maxRows: Int, fetch: (offset: Int) -> List<T>): List<T>? {
        val rows = mutableListOf<T>()
        var offset = 0
        while (offset < maxRows) {
            val page = fetch(offset)
            rows += page
            if (page.size < pageSize) return rows
            offset += pageSize
        }
        return null
    }
}
