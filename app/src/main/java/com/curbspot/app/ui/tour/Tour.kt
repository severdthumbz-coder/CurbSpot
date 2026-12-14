package com.curbspot.app.ui.tour

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The screen each stop of the tour shows behind its card. */
enum class TourArea { SEARCH, PARKING, HISTORY, FAVORITES, VEHICLE, SETTINGS }

private data class TourStop(val area: TourArea, val title: String, val text: String)

private val stops = listOf(
    TourStop(
        TourArea.SEARCH,
        "Welcome to CurbSpot",
        "A short walk through each part of the app. Parking counts are estimates and much of the data " +
            "is made up for now, so always follow the posted signs.",
    ),
    TourStop(
        TourArea.SEARCH,
        "Search",
        "Enter an address, store or landmark, or use Follow me. The map and the list show blocks " +
            "nearby. In Los Angeles, vacant meters with live sensors are counted.",
    ),
    TourStop(
        TourArea.SEARCH,
        "A block and the drive there",
        "After a search, Spot details shows sides, rules and signs, and area statistics are there " +
            "too. New York rules come from posted-sign data where a block can be matched. " +
            "Head there follows your drive and alerts you as you get close.",
    ),
    TourStop(
        TourArea.PARKING,
        "Parking",
        "Save where the car is: check the pin, pick the side of the street, set how long you expect " +
            "to stay, then Start parking. In New York, where the signs can be read, you see how long the " +
            "side stays legal. While parked you get a timer, reminders, a note and photo, directions " +
            "back and Share location.",
    ),
    TourStop(
        TourArea.HISTORY,
        "History",
        "Past parking as a list or on a map, with what you spent. Open one to share it or park " +
            "there again.",
    ),
    TourStop(
        TourArea.FAVORITES,
        "Favorites",
        "Save Home, Work and other places, by address or from where you are. CurbSpot can alert " +
            "you when you are within a mile of a favorite.",
    ),
    TourStop(
        TourArea.VEHICLE,
        "Vehicle",
        "Enter your car's details and choose the picture that stands for it on the map.",
    ),
    TourStop(
        TourArea.SETTINGS,
        "Settings",
        "Day or night colors, reminder times, alerts and your car's Bluetooth. You can take this " +
            "tour again from here. Settings opens from the Search screen.",
    ),
)

/** A card over the screen being described. [step] counts from zero. */
@Composable
fun TourCard(step: Int, onStep: (Int) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val index = step.coerceIn(0, stops.lastIndex)
    val stop = stops[index]
    val last = index == stops.lastIndex
    BackHandler { if (index > 0) onStep(index - 1) else onDone() }
    ElevatedCard(modifier.fillMaxWidth().padding(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1} of ${stops.size}", style = MaterialTheme.typography.labelMedium)
            Text(stop.title, style = MaterialTheme.typography.titleLarge)
            // Scrolls if large text would push the buttons off the screen.
            Column(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                Text(stop.text)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!last) TextButton(onClick = onDone) { Text("Skip tour") }
                Spacer(Modifier.weight(1f))
                if (index > 0) TextButton(onClick = { onStep(index - 1) }) { Text("Back") }
                Button(onClick = { if (last) onDone() else onStep(index + 1) }) {
                    Text(if (last) "Done" else "Next")
                }
            }
        }
    }
}

fun tourAreaAt(step: Int): TourArea = stops[step.coerceIn(0, stops.lastIndex)].area
