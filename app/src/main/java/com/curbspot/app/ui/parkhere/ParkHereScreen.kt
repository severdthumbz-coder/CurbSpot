package com.curbspot.app.ui.parkhere

import com.curbspot.app.ui.components.pickTimeBetween
import com.curbspot.app.ui.components.TemporarySign
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.curbspot.app.ui.components.rememberParkedPlace
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.ReminderPlanner
import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.ui.components.heading
import com.curbspot.app.domain.logic.VehicleFacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Money
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.ui.components.CURB_ZOOM
import com.curbspot.app.ui.components.Loading
import com.curbspot.app.ui.components.NoteAndPhoto
import com.curbspot.app.ui.components.ParkingMap
import com.curbspot.app.ui.components.PinPickerDialog
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.UnverifiedSidesNote
import com.curbspot.app.ui.components.WarningCard
import com.curbspot.app.ui.components.formatDateTime
import com.curbspot.app.ui.components.formatMinutes
import com.curbspot.app.ui.components.openInMaps
import com.curbspot.app.ui.components.shareText
import com.curbspot.app.ui.permissions.ExactAlarmCard
import com.curbspot.app.ui.permissions.NotificationPermissionCard
import com.curbspot.app.ui.permissions.rememberLocationRequest
import com.curbspot.app.ui.permissions.rememberNotificationRequest
import com.curbspot.app.ui.permissions.rememberPermissionStatus
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
fun ParkHereScreen(
    onFindSpot: () -> Unit,
    viewModel: ParkHereViewModel = hiltViewModel(),
) {
    val active by viewModel.active.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val session = active.session
    Column(Modifier.fillMaxSize()) {
        ScreenBar(if (session == null) "Park Here" else "Your parked car")
        if (!active.loaded || (session == null && form.loading)) {
            Loading()
            return@Column
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session == null) {
                StartForm(form, viewModel, onFindSpot)
            } else {
                ActiveSession(session, viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartForm(form: ParkForm, viewModel: ParkHereViewModel, onFindSpot: () -> Unit) {
    val (permissions, refresh) = rememberPermissionStatus()
    val requestLocation = rememberLocationRequest {
        refresh()
        viewModel.locate()
    }
    // Ask for notifications when they first matter; parking still starts if the answer is no.
    val startAfterPermission = rememberNotificationRequest {
        refresh()
        viewModel.start()
    }
    // A fresh fix every time the form appears.
    LaunchedEffect(Unit) { viewModel.locate() }

    OutlinedTextField(
        value = form.address,
        onValueChange = viewModel::setAddress,
        label = { Text("Address or note") },
        modifier = Modifier.fillMaxWidth(),
    )
    form.zoneId?.let { Text("Parking Zone ID: $it") }

    if (form.sides.isNotEmpty()) {
        Section("Which side did you park on?") {
            if (form.fromPin) Text("Block found from your pin: ${form.blockStreet}.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                form.sides.forEach { side ->
                    FilterChip(
                        selected = form.side == side,
                        onClick = { viewModel.setSide(side) },
                        label = { Text(side.label) },
                    )
                }
            }
            form.side?.let {
                val estimate = VehicleFacing.heading(it, form.segmentId, form.facingReversed)
                val heading = form.carLocation?.let { car -> rememberParkedPlace(car, estimate, it).second } ?: estimate
                val basis = if (form.oneWay) "from one-way street data" else "assuming two-way traffic"
                Text("Vehicle shown facing ${VehicleFacing.compass(heading)}, $basis.")
                OutlinedButton(onClick = { viewModel.turnAround() }) { Text("Turn it around") }
            }
            if (!form.sidesVerified) UnverifiedSidesNote()
            val windows = CurbSchedule.windowsFor(form.rules, form.side)
            when {
                form.side == null -> Text("Tap the side your car is on.")
                form.fromPin && !form.rulesArePosted ->
                    Text("No posted-sign data for this block, so there are no cleaning reminders.")
                windows.isEmpty() -> Text("No cleaning rule on file for this side.")
                else -> windows.forEach { Text("Move for cleaning: ${CurbSchedule.describe(it)}") }
            }
            if (form.rulesArePosted && form.side != null) MoveByPreview(form, viewModel)
            if (form.fromPin) {
                if (form.rulesArePosted) Text("Times come from NYC sign data. Check the posted signs.")
                Text("If the car is drawn on the wrong side of the street, use Adjust pin.")
            }
        }
    } else {
        Section("No street rules linked") {
            Text(
                if (form.findingBlock) {
                    "Finding the block from your pin..."
                } else {
                    "The block couldn't be found from your pin. Choose a spot from search for reminders."
                },
            )
            OutlinedButton(onClick = onFindSpot) { Text("Find a spot") }
        }
    }

    HydrantWarning(form)

    Section("Expected parking time") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            FilledTonalIconButton(onClick = { viewModel.setDuration(form.durationMinutes - 15) }) {
                Icon(Icons.Default.Remove, contentDescription = "15 minutes less")
            }
            Text(
                if (form.beforeLimit) "Before the limit" else formatMinutes(form.durationMinutes),
                style = MaterialTheme.typography.headlineSmall,
            )
            FilledTonalIconButton(onClick = { viewModel.setDuration(form.durationMinutes + 15) }) {
                Icon(Icons.Default.Add, contentDescription = "15 minutes more")
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 60, 120, 240, 480).forEach { minutes ->
                FilterChip(
                    selected = !form.beforeLimit && form.durationMinutes == minutes,
                    onClick = { viewModel.setDuration(minutes) },
                    label = { Text(formatMinutes(minutes)) },
                )
            }
        }
    }
    form.maxStayMinutes?.let {
        if (!form.beforeLimit && form.durationMinutes > it) WarningCard("The maximum stay here is ${formatMinutes(it)}.")
    }

    OutlinedTextField(
        value = form.cost,
        onValueChange = viewModel::setCost,
        label = { Text("Cost in dollars (optional)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
        value = form.note,
        onValueChange = viewModel::setNote,
        label = { Text("Note (level, sign, cross street)") },
        modifier = Modifier.fillMaxWidth(),
    )

    var adjusting by rememberSaveable { mutableStateOf(false) }
    Section("Car location") {
        val fix = form.fix
        val accuracy = fix?.accuracyMeters?.toInt()?.let { "$it m" } ?: "an unknown distance"
        Text(
            when {
                form.adjusted != null -> "Using the pin you placed"
                form.locating && fix != null -> "Improving the GPS fix, within $accuracy so far..."
                form.locating -> "Getting a GPS fix..."
                form.useSpotLocation -> "Using the selected spot's position (approximate)"
                fix != null -> "GPS fix, accurate to about $accuracy"
                form.spotLocation != null -> "No GPS fix. The spot's approximate position will be saved."
                else -> "No location yet"
            },
        )
        val car = form.carLocation
        if (car != null) {
            ParkingMap(
                target = car,
                carLocation = car,
                carHeading = form.side?.let { VehicleFacing.heading(it, form.segmentId, form.facingReversed) },
                carSide = form.side,
                interactive = false,
                zoom = CURB_ZOOM,
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
            OutlinedButton(onClick = { adjusting = true }) { Text("Adjust pin") }
        }
        if (form.farFromSpot && form.adjusted == null) {
            Text("You are not near the selected spot.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = !form.useSpotLocation, onCheckedChange = { viewModel.setUseSpotLocation(!it) })
                Text("  Save my GPS position instead")
            }
        }
        if (!form.locating && form.adjusted == null && !form.useSpotLocation &&
            (fix?.accuracyMeters ?: 0f) > 20f
        ) {
            Text("The GPS fix is rough here. Check the pin before saving.")
        }
        OutlinedButton(onClick = {
            if (permissions.preciseLocation) viewModel.refreshLocation() else requestLocation()
        }) { Text(if (permissions.preciseLocation) "Refresh location" else "Allow precise location") }
    }
    val car = form.carLocation
    if (adjusting && car != null) {
        PinPickerDialog(
            start = car,
            heading = form.side?.let { VehicleFacing.heading(it, form.segmentId, form.facingReversed) },
            onPick = {
                viewModel.adjust(it)
                adjusting = false
            },
            onDismiss = { adjusting = false },
        )
    }

    ExactAlarmCard(permissions)
    form.error?.let { WarningCard(it) }
    Button(onClick = startAfterPermission, enabled = !form.findingBlock && (!form.locating || form.adjusted != null), modifier = Modifier.fillMaxWidth()) {
        Text("Start parking")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveSession(session: ParkingSession, viewModel: ParkHereViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (permissions, refresh) = rememberPermissionStatus()
    val zone = ZoneId.of(session.timeZoneId)
    val now by produceState(viewModel.now(), session.id) {
        while (true) {
            value = viewModel.now()
            delay(1_000)
        }
    }
    var cost by rememberSaveable(session.id) { mutableStateOf(Money.plain(session.costCents)) }
    var costStatus by remember { mutableStateOf<String?>(null) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    // The time the car left, when the driver sets it themselves.
    var endTime by remember { mutableStateOf<Instant?>(null) }
    var endError by remember { mutableStateOf<String?>(null) }

    if (viewModel.blockedByActiveSession) {
        WarningCard("End this session before you start another one.")
    }
    Text(session.address, style = MaterialTheme.typography.titleLarge)
    session.side?.let { Text(it.label) }
    session.parkingZoneId?.let { Text("Parking Zone ID: $it") }

    Section("Time parked") {
        Text(clockText(Duration.between(session.startedAt, now)), style = MaterialTheme.typography.displayMedium)
        val left = Duration.between(now, session.expectedEndAt)
        Text(
            if (left.isNegative) "Overdue by ${clockText(left.negated())}" else "${clockText(left)} remaining",
            color = if (left.isNegative) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text("Expected by ${formatDateTime(session.expectedEndAt, zone)}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60).forEach {
                OutlinedButton(onClick = { viewModel.extend(it) }) { Text("+${formatMinutes(it)}") }
            }
        }
    }

    val suspended by produceState(emptySet<LocalDate>(), session.cityId) {
        value = viewModel.suspendedDates(session.cityId)
    }
    val move = MoveByRules.next(ReminderPlanner.termsOf(session), session.startedAt, now, zone, suspended)
    if (move != null) {
        val time = formatDateTime(move.at, zone)
        WarningCard(
            when {
                move.reason == MoveReason.TEMPORARY && move.at > now -> "Temporary sign: move by $time."
                move.reason == MoveReason.TEMPORARY ->
                    "The temporary sign you noted has applied since $time. Move your car."
                !session.signsRead && move.at <= now -> "Scheduled street cleaning is in effect on your side now."
                !session.signsRead -> "Move before $time for street cleaning."
                move.at > now && move.reason == MoveReason.TIME_LIMIT ->
                    "Legal until $time, when the posted time limit runs out."
                move.at > now -> "Legal until $time, when ${move.reason.label} starts."
                move.reason == MoveReason.TIME_LIMIT -> "The posted time limit ran out at $time."
                else -> "Signs on your side don't allow parking now (${move.reason.label}). Check them."
            },
            urgency = MoveByRules.urgency(move.at, now),
        )
    } else if (session.signsRead) {
        Text("The signs read on your side set no time to move by.")
    }
    if (session.signsRead || move?.reason == MoveReason.TEMPORARY) {
        MoveByRules.leaveBy(move, now)?.takeIf { it != session.expectedEndAt }?.let { leave ->
            OutlinedButton(onClick = { viewModel.leaveBy(leave) }) {
                Text("Expect to leave by ${formatDateTime(leave, zone)} (10 min early)")
            }
        }
    }

    Section("Temporary sign (optional)") {
        TemporarySign(
            session,
            now = now,
            // Said only when a posted rule, not this sign, is what ends the stay.
            postedSooner = move?.takeIf { it.reason != MoveReason.TEMPORARY }?.at,
            onTime = viewModel::setTemporarySign,
            onPhoto = { viewModel.saveTemporarySignPhoto(session.id, it) },
        )
    }

    NotificationPermissionCard(permissions, refresh)
    ExactAlarmCard(permissions)

    Section("Cost of this session") {
        OutlinedTextField(
            value = cost,
            onValueChange = {
                cost = it
                costStatus = null
            },
            label = { Text("Dollars") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
        )
        OutlinedButton(onClick = {
            costStatus = if (viewModel.saveCost(session.id, cost)) "Saved" else "Enter an amount like 4.50"
        }) { Text("Save cost") }
        costStatus?.let { Text(it) }
    }

    Section("Note and photo") {
        NoteAndPhoto(
            session,
            onSaveNote = { viewModel.saveNote(session.id, it) },
            onPhoto = { viewModel.savePhoto(session.id, it) },
        )
    }

    Section("Find my car") {
        ParkingMap(
            target = session.location,
            carLocation = session.location,
            carHeading = session.heading,
            carSide = session.side,
            interactive = false,
            zoom = CURB_ZOOM,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        )
        rememberParkedPlace(session.location, session.heading, session.side).second?.let {
            Text("Facing ${VehicleFacing.compass(it)}")
            OutlinedButton(onClick = { viewModel.turnAround(session) }) { Text("Turn it around") }
        }
        Button(onClick = { openInMaps(context, session.location, "My car") }) { Text("Navigate to my car") }
        OutlinedButton(
            onClick = { scope.launch { shareText(context, viewModel.shareMessage(session), session.photoPath) } },
        ) { Text("Share location") }
    }

    Button(onClick = { confirmEnd = true }, modifier = Modifier.fillMaxWidth()) { Text("End parking") }
    OutlinedButton(
        onClick = {
            endError = null
            pickTimeBetween(context, zone, session.startedAt, viewModel.now(), { endTime = it }, { endError = it })
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("End at a set time") }
    Text("Use this if the car left earlier, for example if someone else moved it.")
    endError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    endTime?.let { time ->
        AlertDialog(
            onDismissRequest = { endTime = null },
            title = { Text("End at ${formatDateTime(time, zone)}?") },
            text = { Text("The session is saved to history as ending then. Its reminders are cancelled.") },
            confirmButton = {
                TextButton(onClick = {
                    endTime = null
                    viewModel.end(cost, time)
                }) { Text("End parking") }
            },
            dismissButton = { TextButton(onClick = { endTime = null }) { Text("Cancel") } },
        )
    }
    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End this session?") },
            text = { Text("It moves to history and its reminders are cancelled.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnd = false
                    viewModel.end(cost)
                }) { Text("End parking") }
            },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Cancel") } },
        )
    }
}

private fun clockText(duration: Duration): String {
    val seconds = duration.seconds.coerceAtLeast(0)
    return "%d:%02d:%02d".format(seconds / 3600, seconds % 3600 / 60, seconds % 60)
}

/** The latest the car could stay if parked on the chosen side now. */
@Composable
private fun MoveByPreview(form: ParkForm, viewModel: ParkHereViewModel) {
    val zone = ZoneId.of(form.timeZoneId)
    val now by produceState(viewModel.now(), form.cityId) {
        while (true) {
            value = viewModel.now()
            delay(30_000)
        }
    }
    val suspended by produceState(emptySet<LocalDate>(), form.cityId) {
        value = viewModel.suspendedDates(form.cityId)
    }
    val terms = MoveByRules.terms(form.curb, form.side)
    if (terms == null) {
        Text("No \"move by\" time: a sign on this side couldn't be read, or none of it allows parking.")
        return
    }
    val move = MoveByRules.next(terms, now, now, zone, suspended)
    when {
        move == null -> Text("The signs read on this side set no time to move by.")
        move.at <= now -> WarningCard("Signs on this side don't allow parking now (${move.reason.label}).")
        else -> {
            WarningCard(
                "Legal until ${formatDateTime(move.at, zone)} (${move.reason.label})",
                urgency = MoveByRules.urgency(move.at, now),
            )
            MoveByRules.leaveBy(move, now)?.let { leave ->
                FilterChip(
                    selected = form.beforeLimit,
                    onClick = { viewModel.setBeforeLimit(!form.beforeLimit) },
                    label = { Text("Expect to leave by ${formatDateTime(leave, zone)} (10 min early)") },
                )
            }
            if (!form.beforeLimit && now.plus(Duration.ofMinutes(form.durationMinutes.toLong())) > move.at) {
                WarningCard("Your expected parking time runs past that.")
            }
        }
    }
    Text(
        "Counts every sign on this side, so it may be earlier than your exact spot needs.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val hasKey by viewModel.hasSuspensionKey.collectAsStateWithLifecycle()
    if (form.cityId == "nyc" && !hasKey) {
        Text(
            "Holiday suspensions are included. Snow and emergency suspensions are not checked.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** GPS can be off by more than the 15 ft rule, so this warns a little wider than the rule. */
@Composable
private fun HydrantWarning(form: ParkForm) {
    val car = form.carLocation ?: return
    val nearest = form.hydrants?.minOfOrNull { Geo.distanceMeters(it, car) } ?: return
    if (nearest > HYDRANT_WARNING_METERS) return
    WarningCard(
        "A fire hydrant is about ${(nearest * 3.28084).toInt()} ft from the pin. NYC bans parking within " +
            "15 ft of one, so check before you leave.",
    )
}

private const val HYDRANT_WARNING_METERS = 9.0
