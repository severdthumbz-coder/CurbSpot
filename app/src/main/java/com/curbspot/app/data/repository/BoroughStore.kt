package com.curbspot.app.data.repository

import com.curbspot.app.domain.logic.SignGrid
import com.curbspot.app.domain.logic.SignRow
import java.io.File
import java.io.IOException
import java.time.Instant

/** The five boroughs, as the city's sign data names them. */
enum class Borough(val id: String, val label: String, val dataName: String) {
    MANHATTAN("manhattan", "Manhattan", "Manhattan"),
    BROOKLYN("brooklyn", "Brooklyn", "Brooklyn"),
    QUEENS("queens", "Queens", "Queens"),
    BRONX("bronx", "The Bronx", "Bronx"),
    STATEN_ISLAND("staten-island", "Staten Island", "Staten Island"),
}

/** Signs read from the downloaded boroughs. [savedAt] is the oldest download that contributed. */
data class LocalSigns(val rows: List<SignRow>, val savedAt: Instant)

/**
 * Whole boroughs of posted signs kept on the phone. Each borough is a folder of files, one for each
 * square of the grid in [SignGrid], and a download is built aside and swapped in only when complete,
 * so an interrupted one never replaces a good copy.
 */
class BoroughStore(private val root: File) {

    /** When this borough was downloaded, or null if it is not on the phone. */
    fun savedAt(borough: Borough): Instant? = meta(borough)?.first

    fun rowCount(borough: Borough): Int = meta(borough)?.second ?: 0

    fun sizeBytes(borough: Borough): Long =
        File(root, borough.id).listFiles()?.sumOf { it.length() } ?: 0L

    fun delete(borough: Borough) {
        File(root, borough.id).deleteRecursively()
        File(root, "${borough.id}.tmp").deleteRecursively()
    }

    /** Starts a fresh copy of [borough] beside the one in use. */
    fun begin(borough: Borough): Download {
        val aside = File(root, "${borough.id}.tmp")
        aside.deleteRecursively()
        if (!aside.mkdirs()) throw IOException("Could not make room for the download")
        return Download(borough, aside)
    }

    inner class Download internal constructor(private val borough: Borough, private val aside: File) {
        private var rows = 0

        fun add(page: List<SignRow>) {
            page.groupBy { SignGrid.bucket(it.x) to SignGrid.bucket(it.y) }.forEach { (key, signs) ->
                File(aside, "${key.first}_${key.second}.tsv")
                    .appendText(signs.joinToString("") { SignGrid.encode(it) + "\n" })
            }
            rows += page.size
        }

        /** Swaps the new copy in. */
        fun finish(savedAt: Instant) {
            File(aside, META).writeText("${savedAt.toEpochMilli()}\t$rows\n")
            val live = File(root, borough.id)
            live.deleteRecursively()
            if (!aside.renameTo(live)) throw IOException("Could not save the download")
        }

        fun abort() {
            aside.deleteRecursively()
        }
    }

    /** The downloaded signs inside the box of [reach] feet around the point, or null if there are none. */
    fun signsAround(x: Double, y: Double, reach: Double): LocalSigns? {
        val rows = mutableListOf<SignRow>()
        var oldest: Instant? = null
        for (borough in Borough.entries) {
            val saved = savedAt(borough) ?: continue
            val dir = File(root, borough.id)
            val found = SignGrid.around(x, y, reach).flatMap { (gx, gy) ->
                val file = File(dir, "${gx}_$gy.tsv")
                if (file.isFile) {
                    try {
                        file.readLines().mapNotNull { SignGrid.decode(it) }
                    } catch (e: IOException) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }.filter { it.x in x - reach..x + reach && it.y in y - reach..y + reach }
            if (found.isNotEmpty()) {
                rows += found
                if (oldest == null || saved < oldest) oldest = saved
            }
        }
        return oldest?.let { LocalSigns(rows, it) }
    }

    private fun meta(borough: Borough): Pair<Instant, Int>? = try {
        val parts = File(File(root, borough.id), META).readText().trim().split('\t')
        Instant.ofEpochMilli(parts[0].toLong()) to parts[1].toInt()
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    private companion object {
        const val META = "meta.txt"
    }
}
