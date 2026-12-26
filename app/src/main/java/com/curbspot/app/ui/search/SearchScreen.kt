package com.curbspot.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.curbspot.app.background.HeadingService
import com.curbspot.app.domain.logic.Approach
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.MeterBlock
import com.curbspot.app.domain.model.PlaceKind
import com.curbspot.app.domain.model.SearchTarget
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.ui.components.DemoDataNotice
import com.curbspot.app.ui.components.ParkingMap
import com.curbspot.app.ui.components.PostedRulesNote
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.SpotBadge
import com.curbspot.app.ui.components.UnverifiedSidesNote
import com.curbspot.app.ui.components.chanceLabel
import com.curbspot.app.ui.components.openInMaps
import com.curbspot.app.ui.permissions.rememberLocationRequest
import com.curbspot.app.ui.permissions.rememberNotificationRequest
import com.curbspot.app.ui.permissions.rememberPermissionStatus
import com.curbspot.app.ui.theme.LocalDarkTheme
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onOpenSpot: (String, String?) -> Unit,
    onOpenStats: (String, GeoPoint, String?) -> Unit,
    onOpenSettings: () -> Unit,
    onParkHere: (GeoPoint) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val lifecycle = LocalLifecycleOwner.current
    val dark = LocalDarkTheme.current
    val (permissions, refreshPermissions) = rememberPermissionStatus()
    val requestLocation = rememberLocationRequest { granted ->
        refreshPermissions()
        if (granted) viewModel.locate()
    }
    val context = LocalContext.current
    val startHeading = rememberNotificationRequest {
        if (viewModel.headThere()) HeadingService.start(context)
    }
    val requestPreciseLocation = rememberLocationRequest {
        refreshPermissions()
    }
    var needsPrecise by remember { mutableStateOf(false) }
    val heading = state.trip != null
    val view = LocalView.current
    DisposableEffect(heading) {
        view.keepScreenOn = heading
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        if (!permissions.location) requestLocation()
    }
    LaunchedEffect(lifecycle) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refresh()
                delay(60_000)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Find parking") {
            IconButton(onClick = { viewModel.setTheme(if (dark) ThemeMode.DAY else ThemeMode.NIGHT) }) {
                Icon(
                    if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = if (dark) "Switch to day mode" else "Switch to night mode",
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings")
            }
        }

        Row(Modifier.padding(horizontal = 16.dp)) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                AssistChip(onClick = { expanded = true }, label = { Text("City: ${state.city.name}") })
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    state.cities.forEach { city ->
                        DropdownMenuItem(
                            text = { Text(city.name) },
                            onClick = {
                                expanded = false
                                viewModel.selectCity(city.id)
                            },
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text("Address, store or landmark") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                viewModel.search()
            }),
            trailingIcon = {
                IconButton(onClick = {
                    focus.clearFocus()
                    viewModel.search()
                }) { Icon(Icons.Default.Search, contentDescription = "Search") }
            },
        )
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))

        state.trip?.let { trip ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Heading to ${trip.destination.label}" +
                        (trip.distanceMeters?.let { " \u2022 ${Approach.distanceText(it)}" } ?: ""),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                )
                if (!state.following) {
                    TextButton(onClick = { viewModel.setFollowing(true) }) { Text("Follow me") }
                }
                TextButton(onClick = viewModel::stopHeading) { Text("Stop") }
            }
        }

        val liveBlocks = (state.live as? LiveParking.Loaded)?.blocks.orEmpty()
        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
            ParkingMap(
                target = state.cameraTarget,
                modifier = Modifier.fillMaxSize(),
                userLocation = state.userLocation,
                reports = state.reports,
                onReportClick = { onOpenSpot(it.segment.id, null) },
                destination = state.trip?.destination?.location ?: state.destination?.point,
                destinationTitle = state.trip?.destination?.label ?: state.destination?.label.orEmpty(),
                follow = state.trip?.position?.takeIf { state.following },
                onUserPan = { viewModel.setFollowing(false) },
                driving = state.trip != null,
                driveView = state.trip != null,
                userHeading = state.trip?.heading,
                meters = liveBlocks.flatMap { it.spaces },
                traffic = true,
                onParkHere = state.userLocation?.takeIf { state.trip == null }?.let { point -> { onParkHere(point) } },
            )
        }
        DemoDataNotice(
            liveMeters = liveBlocks.isNotEmpty(),
            postedRules = (state.destination?.report ?: state.reports.firstOrNull())?.segment?.rulesArePosted == true,
        )

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.places.forEach { place ->
                        ActionChip(
                            place.kind.label,
                            if (place.kind == PlaceKind.HOME) Icons.Default.Home else Icons.Default.Work,
                        ) {
                            focus.clearFocus()
                            viewModel.show(SearchTarget(place.cityId, place.label, place.location))
                        }
                    }
                    ActionChip("My location", Icons.Default.MyLocation) {
                        if (permissions.location) viewModel.locate() else requestLocation()
                    }
                    ActionChip("Area stats", Icons.Default.BarChart) {
                        onOpenStats(
                            state.city.id,
                            state.cameraTarget,
                            state.destination?.report?.segment?.streetName,
                        )
                    }
                    ActionChip("Show ${state.city.name}", Icons.Default.Map, viewModel::showCity)
                }
            }
            state.message?.let { message ->
                item { Text(message, color = MaterialTheme.colorScheme.error) }
            }
            state.live?.takeIf { it != LiveParking.NotCovered }?.let { live ->
                item { LiveMetersCard(live, state.city.timeZoneId) }
            }
            state.destination?.let { destination ->
                item {
                    val going = state.trip?.destination?.label == destination.label
                    DestinationCard(
                        destination,
                        live = liveBlocks,
                        going = going,
                        needsPrecise = needsPrecise && !permissions.preciseLocation,
                        onHeadThere = {
                            focus.clearFocus()
                            if (going) {
                                viewModel.stopHeading()
                            } else if (permissions.preciseLocation) {
                                startHeading()
                            } else {
                                needsPrecise = true
                                requestPreciseLocation()
                            }
                        },
                        onDirections = {
                            val point = destination.point ?: destination.report.segment.location
                            openInMaps(context, point, destination.label)
                        },
                    ) {
                        onOpenSpot(destination.report.segment.id, destination.label)
                    }
                }
            }
            items(
                state.reports.filter { it.segment.id != state.destination?.report?.segment?.id },
                key = { it.segment.id },
            ) { report ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenSpot(report.segment.id, null) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { SpotBadge(report.estimate.totalSpots) },
                        headlineContent = { Text(report.segment.displayName) },
                        supportingContent = {
                            val rules = if (report.segment.rulesArePosted) "posted rules, " else ""
                            Text("${chanceLabel(report.estimate.probability)} (${rules}simulated)")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

@Composable
private fun DestinationCard(
    destination: DestinationResult,
    live: List<MeterBlock>,
    going: Boolean,
    needsPrecise: Boolean,
    onHeadThere: () -> Unit,
    onDirections: () -> Unit,
    onDetails: () -> Unit,
) {
    val report = destination.report
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Section(destination.label, Modifier.clickable(onClick = onDetails)) {
        // What sensors see takes the place of the made-up count wherever they report.
        val observed = live.isNotEmpty()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpotBadge(if (observed) live.sumOf { it.vacant } else report.estimate.totalSpots)
            Column {
                Text(
                    if (observed) "vacant metered spaces nearby" else "open spots on ${report.segment.streetName}",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    if (observed) {
                        "Live sensors, within about 1,000 ft"
                    } else {
                        "${chanceLabel(report.estimate.probability)} (simulated)"
                    },
                    color = muted,
                )
            }
        }
        report.estimate.sides.forEach { side ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column {
                Text(
                    when {
                        observed -> side.side.label
                        report.segment.rulesArePosted ->
                            "${side.side.label}: ${side.estimatedSpots} open of ${side.spaces} legal"
                        else -> "${side.side.label}: ${side.estimatedSpots} of ${side.spaces}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                side.blockedReason?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(side.side.drivingHint, style = MaterialTheme.typography.bodySmall, color = muted)
                report.segment.alternateSide.filter { it.side == side.side }.forEach {
                    Text(
                        "Move ${CurbSchedule.describe(it.window)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        if (!report.segment.sidesVerified) UnverifiedSidesNote()
        if (report.segment.rulesArePosted) PostedRulesNote(report.segment.hasUnreadSigns, report.segment.hydrants != null)
        if (report.segment.alternateSide.isNotEmpty()) {
            val recommended = destination.recommendedSide
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    if (recommended != null) {
                        "Alternate-side parking: use the ${recommended.label.lowercase()}"
                    } else {
                        "Alternate-side parking: neither side can be used right now"
                    },
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        Button(onClick = onHeadThere, modifier = Modifier.fillMaxWidth()) {
            Text(if (going) "Stop heading there" else "Head there")
        }
        if (needsPrecise) {
            Text("Head there needs precise location.", color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = onDirections, modifier = Modifier.fillMaxWidth()) { Text("Open in Maps") }
        OutlinedButton(onClick = onDetails, modifier = Modifier.fillMaxWidth()) { Text("Spot details") }
    }
}
