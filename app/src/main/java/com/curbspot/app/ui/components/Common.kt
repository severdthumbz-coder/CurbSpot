package com.curbspot.app.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.curbspot.app.domain.logic.Urgency
import com.curbspot.app.ui.theme.LocalDarkTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.curbspot.app.domain.logic.AvailabilityEstimator
import com.curbspot.app.domain.model.GeoPoint
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Same red-to-green ramp as the map markers. */
fun availabilityColor(spots: Int): Color =
    Color.hsv(AvailabilityEstimator.markerHue(spots), 0.85f, 0.8f)

fun chanceLabel(probability: Double): String {
    val word = when {
        probability >= 0.75 -> "Good"
        probability >= 0.4 -> "Fair"
        else -> "Low"
    }
    return "$word chance (${(probability * 100).toInt()}%)"
}

fun formatDateTime(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    at.atZone(zone).format(DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a"))

fun formatMinutes(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "$rest min"
        rest == 0 -> "$hours h"
        else -> "$hours h $rest min"
    }
}

/** Opens the user's default map app; falls back to the browser if none handles geo links. */
fun openInMaps(context: Context, point: GeoPoint, label: String) {
    val position = "${point.lat},${point.lng}"
    val geo = Uri.parse("geo:$position?q=$position(${Uri.encode(label)})")
    val web = Uri.parse("https://www.google.com/maps/search/?api=1&query=$position")
    for (uri in listOf(geo, web)) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next option.
        }
    }
    Toast.makeText(context, "No map app is installed", Toast.LENGTH_LONG).show()
}

/**
 * Offers [text], and the parking photo if there is one, to whichever apps can send them: messages,
 * WhatsApp, email and so on.
 */
fun shareText(context: Context, text: String, photoPath: String? = null) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text)
    val photo = photoPath?.let(::File)?.takeIf { it.isFile && it.length() > 0 }
    if (photo != null) {
        // The photo is in private storage, so the receiving app is lent read access to this file only.
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", photo)
        send.setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
    }
    context.startActivity(Intent.createChooser(send, "Share parking spot"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    // The tab's colour: solid in the light theme, a deep tint in the dark one.
    val scheme = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val bar = if (dark) scheme.primaryContainer else scheme.primary
    val onBar = if (dark) scheme.onPrimaryContainer else scheme.onPrimary
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = bar,
            scrolledContainerColor = bar,
            titleContentColor = onBar,
            navigationIconContentColor = onBar,
            actionIconContentColor = onBar,
        ),
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = { actions() },
    )
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
fun WarningCard(text: String, modifier: Modifier = Modifier, urgency: Urgency = Urgency.NOW) {
    val scheme = MaterialTheme.colorScheme
    // Laid out like a street sign: a pale plate with a heavy border in the colour of the urgency.
    val accent = when (urgency) {
        Urgency.NOW -> scheme.error
        Urgency.SOON -> scheme.tertiary
        Urgency.INFO -> scheme.primary
    }
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        border = BorderStroke(3.dp, accent),
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            color = scheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

@Composable
fun DemoDataNotice(modifier: Modifier = Modifier, liveMeters: Boolean = false, postedRules: Boolean = false) {
    Text(
        if (liveMeters) {
            "Meter sensors are live. Other counts and all rules are demo data. Follow posted signs."
        } else if (postedRules) {
            "Rules are from NYC sign data. How full the curb is, is simulated. Follow posted signs."
        } else {
            "Demo data: availability and rules are simulated. Always follow posted signs."
        },
        modifier = modifier.fillMaxWidth()
            // A soft tint, so the notice is seen without a heavy strip under the map.
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** What the sign data can and cannot tell. */
@Composable
fun PostedRulesNote(unreadSigns: Boolean, hydrantsChecked: Boolean) {
    Text(
        "Legal curb is worked out from NYC sign data, allowing 20 ft a car. " +
            (if (hydrantsChecked) {
                "Curb within 15 ft of a hydrant is taken out; driveways are not."
            } else {
                "Hydrants and driveways are not taken out."
            }) +
            if (unreadSigns) " Some signs here couldn't be read, so check them." else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Open-spot count on the same red-to-green ramp as the map. */
@Composable
fun SpotBadge(spots: Int, modifier: Modifier = Modifier) {
    val color = availabilityColor(spots)
    Box(modifier.size(44.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(
            spots.toString(),
            // Yellow and green need dark digits; red needs white.
            color = if (color.luminance() > 0.3f) Color.Black else Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
fun SpotDot(spots: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).background(availabilityColor(spots), CircleShape))
    }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** Shown where compass side names are a guess. */
@Composable
fun UnverifiedSidesNote() {
    Text(
        "Side names aren't confirmed for this street. Check which way it runs.",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}
