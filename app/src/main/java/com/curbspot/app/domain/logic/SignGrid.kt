package com.curbspot.app.domain.logic

import kotlin.math.floor

/**
 * Sorts signs into squares of [BUCKET_FEET] state plane feet, so that a whole borough can be kept
 * on the phone and the few signs around one block read without loading the rest.
 */
object SignGrid {
    const val BUCKET_FEET = 2000

    fun bucket(feet: Double): Int = floor(feet / BUCKET_FEET).toInt()

    /** Every square that touches the box of [reach] feet around the point. */
    fun around(x: Double, y: Double, reach: Double): List<Pair<Int, Int>> {
        val xs = bucket(x - reach)..bucket(x + reach)
        val ys = bucket(y - reach)..bucket(y + reach)
        return xs.flatMap { gx -> ys.map { gy -> gx to gy } }
    }

    fun encode(row: SignRow): String = listOf(
        row.onStreet, row.fromStreet, row.toStreet, row.side, row.description,
        row.arrow.orEmpty(), row.distanceFeet.toString(), row.x.toString(), row.y.toString(),
    ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }

    /** Null for a damaged line, which is as good as a missing sign. */
    fun decode(line: String): SignRow? {
        val f = line.split('\t')
        if (f.size != FIELDS) return null
        return SignRow(
            f[0], f[1], f[2], f[3], f[4], f[5].ifEmpty { null },
            f[6].toIntOrNull() ?: return null, f[7].toDoubleOrNull() ?: return null, f[8].toDoubleOrNull() ?: return null,
        )
    }

    private const val FIELDS = 9
}
