package com.curbspot.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.curbspot.app.data.repository.Borough
import com.curbspot.app.data.repository.BoroughState
import com.curbspot.app.domain.logic.Cities
import com.curbspot.app.ui.components.Section
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(Locale.getDefault()).withZone(ZoneId.systemDefault())

/** Lets the driver keep a borough's posted signs on the phone, so its rules work without a signal. */
@Composable
fun DownloadedAreasSection(
    cityId: String,
    states: Map<Borough, BoroughState>,
    onDownload: (Borough) -> Unit,
    onCancel: (Borough) -> Unit,
    onDelete: (Borough) -> Unit,
) {
    val here = Cities.name(cityId)
    Section("Downloaded areas") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (cityId in Cities.withDownloads) {
                    "You're in $here. Its boroughs can be downloaded below."
                } else {
                    "You're in $here. There is no real parking-sign data to download for $here in this app yet, " +
                        "so its rules are simulated. New York's boroughs are listed below."
                },
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "Keep a borough's posted parking signs on this phone so its rules load quickly and work " +
                    "without a signal. Downloads are as current as their date; update them from here. " +
                    "Fire hydrants and street-cleaning suspensions still need a connection. " +
                    "Only New York has real sign data in this app.",
                style = MaterialTheme.typography.bodySmall,
            )
            Borough.entries.forEach { borough ->
                BoroughRow(borough, states[borough] ?: BoroughState(), onDownload, onCancel, onDelete)
            }
        }
    }
}

@Composable
private fun BoroughRow(
    borough: Borough,
    state: BoroughState,
    onDownload: (Borough) -> Unit,
    onCancel: (Borough) -> Unit,
    onDelete: (Borough) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(borough.label, style = MaterialTheme.typography.titleSmall)
                Text(status(state), style = MaterialTheme.typography.bodySmall)
            }
            when {
                state.progress != null -> TextButton(onClick = { onCancel(borough) }) { Text("Cancel") }
                state.savedAt == null -> OutlinedButton(onClick = { onDownload(borough) }) { Text("Download") }
                else -> {
                    OutlinedButton(onClick = { onDownload(borough) }) {
                        Text(if (state.newerOnline) "Update" else "Refresh")
                    }
                    TextButton(onClick = { onDelete(borough) }, modifier = Modifier.padding(start = 4.dp)) {
                        Text("Delete")
                    }
                }
            }
        }
        state.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun status(state: BoroughState): String = when {
    state.progress != null -> "Downloading… ${(state.progress * 100).toInt()}%"
    state.savedAt == null -> "Not downloaded"
    else -> "Downloaded ${dateFormat.format(state.savedAt)}, ${megabytes(state.bytes)}" +
        if (state.newerOnline) ". The city has published newer data." else ""
}

private fun megabytes(bytes: Long): String = "%.1f MB".format(bytes / 1_048_576.0)
