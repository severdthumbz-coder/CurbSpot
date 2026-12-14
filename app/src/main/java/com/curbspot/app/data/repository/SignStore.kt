package com.curbspot.app.data.repository

import com.curbspot.app.domain.logic.Hydrant
import com.curbspot.app.domain.logic.SignRow
import com.curbspot.app.domain.model.GeoPoint
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.math.hypot

/** What was downloaded around one point. [hydrants] is null if they could not be fetched. */
data class CurbDownload(val rows: List<SignRow>, val hydrants: List<Hydrant>?, val savedAt: Instant)

/**
 * Keeps downloaded sign data on the phone, so that a block looked at before still has its rules
 * where the signal is weak. Squares are named by their centre in state plane feet.
 */
class SignStore(private val directory: File) {

    fun save(x: Int, y: Int, download: CurbDownload) {
        try {
            directory.mkdirs()
            val text = buildString {
                append("1\t").append(download.savedAt.toEpochMilli()).append('\t')
                append(if (download.hydrants == null) 0 else 1).append('\n')
                download.rows.forEach { row ->
                    listOf(
                        "S", row.onStreet, row.fromStreet, row.toStreet, row.side, row.description,
                        row.arrow.orEmpty(), row.distanceFeet.toString(), row.x.toString(), row.y.toString(),
                    ).joinTo(this, "\t") { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }
                    append('\n')
                }
                download.hydrants?.forEach {
                    append("H\t${it.x}\t${it.y}\t${it.point.lat}\t${it.point.lng}\n")
                }
            }
            // Written aside first, so a stopped app never leaves half a square behind.
            val partial = File(directory, "${x}_$y.tmp")
            partial.writeText(text)
            partial.renameTo(File(directory, "${x}_$y.tsv"))
            prune()
        } catch (e: IOException) {
            // Saving is a convenience; the download in hand is still used.
        }
    }

    /** The saved square nearest to this one, if any is within [withinFeet] and no older than [maxAge]. */
    fun load(x: Int, y: Int, now: Instant, maxAge: Duration, withinFeet: Int = 0): CurbDownload? {
        val files = directory.listFiles { file -> file.name.endsWith(".tsv") } ?: return null
        return files
            .mapNotNull { file ->
                val parts = file.name.removeSuffix(".tsv").split('_')
                val fileX = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val fileY = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                val away = hypot((fileX - x).toDouble(), (fileY - y).toDouble())
                if (away <= withinFeet) away to file else null
            }
            .sortedBy { it.first }
            .firstNotNullOfOrNull { (_, file) -> read(file)?.takeIf { Duration.between(it.savedAt, now) <= maxAge } }
    }

    private fun read(file: File): CurbDownload? = try {
        val lines = file.readLines()
        val header = lines.first().split('\t')
        check(header[0] == "1")
        val rows = mutableListOf<SignRow>()
        val hydrants = mutableListOf<Hydrant>()
        lines.drop(1).forEach { line ->
            val f = line.split('\t')
            if (f[0] == "S") {
                rows += SignRow(
                    f[1], f[2], f[3], f[4], f[5], f[6].ifEmpty { null }, f[7].toInt(), f[8].toDouble(), f[9].toDouble(),
                )
            } else if (f[0] == "H") {
                hydrants += Hydrant(f[1].toDouble(), f[2].toDouble(), GeoPoint(f[3].toDouble(), f[4].toDouble()))
            }
        }
        CurbDownload(rows, hydrants.takeIf { header[2] == "1" }, Instant.ofEpochMilli(header[1].toLong()))
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        // A damaged file is the same as no file.
        null
    }

    private fun prune() {
        val files = directory.listFiles { file -> file.name.endsWith(".tsv") } ?: return
        files.sortedByDescending { it.lastModified() }.drop(MAX_SQUARES).forEach { it.delete() }
    }

    private companion object {
        const val MAX_SQUARES = 200
    }
}
