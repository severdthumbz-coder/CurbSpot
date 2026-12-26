package com.curbspot.app.domain.logic

/** The text shown for a searched or saved place. */
object PlaceLabel {
    /**
     * A street address already says what it is, so the device's own line is used as it is. Only a
     * named place (a shop, a park) keeps its name in front of the address.
     */
    fun make(query: String, addressLine: String?, isStreetAddress: Boolean): String {
        val line = addressLine?.trim()?.removeSuffix(", USA")?.takeIf { it.isNotEmpty() } ?: return query.trim()
        val name = query.trim()
        return when {
            isStreetAddress -> line
            line.contains(name, ignoreCase = true) -> line
            else -> "$name, $line"
        }
    }
}
