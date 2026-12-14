package com.curbspot.app.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.curbspot.app.domain.logic.Approach
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.ui.components.Section
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Observed availability, kept apart from the simulated estimates. */
@Composable
fun LiveMetersCard(live: LiveParking, timeZoneId: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (live) {
        LiveParking.NotCovered -> Unit
        LiveParking.Unavailable -> Section("Live meter sensors") {
            Text("Couldn't reach the Los Angeles meter feed. The counts below are simulated.", color = muted)
        }
        is LiveParking.Loaded -> Section("Live meter sensors") {
            if (live.blocks.isEmpty()) {
                Text(
                    "No sensor readings from the last 24 hours within about 1,000 ft. " +
                        "The counts below are simulated.",
                    color = muted,
                )
                return@Section
            }
            Text(
                "${live.blocks.sumOf { it.vacant }} of ${live.blocks.sumOf { it.reporting }} metered spaces vacant",
                style = MaterialTheme.typography.titleLarge,
            )
            live.blocks.take(SHOWN).forEach { block ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Text(
                        "${block.name}: ${block.vacant} of ${block.reporting} vacant",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        listOfNotNull(
                            Approach.distanceText(block.distanceMeters),
                            block.rate?.let { "$it an hour" },
                            block.timeLimit?.let { "$it limit" },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                }
            }
            val checked = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
                .format(live.checkedAt.atZone(ZoneId.of(timeZoneId)))
            Text(
                "Los Angeles city sensors, checked at $checked. Metered spaces only. " +
                    "A vacant space may still be restricted, so check the posted signs.",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
    }
}

private const val SHOWN = 6
