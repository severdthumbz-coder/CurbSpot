package com.curbspot.app.ui.components

import java.time.ZoneId
import java.time.LocalDateTime
import java.time.Instant
import android.app.TimePickerDialog
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.curbspot.app.domain.model.ParkingSession
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_PHOTO_PIXELS = 1200

private fun newPhotoFile(context: Context): File {
    val folder = File(context.filesDir, "parking_photos").apply { mkdirs() }
    return File(folder, "spot_${System.currentTimeMillis()}.jpg")
}

/** Scaled down, because a full camera frame is far larger than the screen. */
private fun loadPhoto(file: File): ImageBitmap? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // ImageDecoder also turns the picture the right way up.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize((longest / MAX_PHOTO_PIXELS).coerceAtLeast(1))
        }.asImageBitmap()
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = (longest / MAX_PHOTO_PIXELS).coerceAtLeast(1)
        }
        BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }
} catch (e: IOException) {
    null
}

/** A note and a photo to help find the car again. */
@Composable
fun NoteAndPhoto(session: ParkingSession, onSaveNote: (String) -> Unit, onPhoto: (String) -> Unit) {
    val context = LocalContext.current
    var note by rememberSaveable(session.id) { mutableStateOf(session.note) }
    var pending by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val path = pending
        pending = null
        if (path != null) {
            if (saved) onPhoto(path) else File(path).delete()
        }
    }
    val image by produceState<ImageBitmap?>(null, session.photoPath) {
        value = session.photoPath?.let { path -> withContext(Dispatchers.IO) { loadPhoto(File(path)) } }
    }

    OutlinedTextField(
        value = note,
        onValueChange = { note = it },
        label = { Text("Note (level, sign, cross street)") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(onClick = { onSaveNote(note) }, enabled = note.trim() != session.note) { Text("Save note") }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = "Photo of where you parked",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedButton(onClick = {
        val file = newPhotoFile(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
        pending = file.path
        try {
            camera.launch(uri)
        } catch (e: ActivityNotFoundException) {
            pending = null
            error = "No camera app found"
        }
    }) { Text(if (session.photoPath == null) "Add photo" else "Retake photo") }
    error?.let { Text(it) }
}

/**
 * For a notice the city's sign data doesn't have, such as for construction or a film shoot: the
 * driver enters when to be gone, and can keep a photo of the sign.
 */
@Composable
fun TemporarySign(
    session: ParkingSession,
    now: Instant,
    postedSooner: Instant?,
    onTime: (Instant?) -> Unit,
    onPhoto: (String) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.of(session.timeZoneId)
    var pending by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val path = pending
        pending = null
        if (path != null) {
            if (saved) onPhoto(path) else File(path).delete()
        }
    }
    val image by produceState<ImageBitmap?>(null, session.tempSignPhoto) {
        value = session.tempSignPhoto?.let { path -> withContext(Dispatchers.IO) { loadPhoto(File(path)) } }
    }

    fun pick() {
        val start = (session.tempMoveBy ?: now).atZone(zone)
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        // The picker counts months from zero.
                        val chosen = LocalDateTime.of(year, month + 1, day, hour, minute).atZone(zone).toInstant()
                        if (chosen > Instant.now()) {
                            error = null
                            onTime(chosen)
                        } else {
                            error = "That time has passed. Enter when you next have to be gone."
                        }
                    },
                    start.hour,
                    start.minute,
                    false,
                ).show()
            },
            start.year,
            start.monthValue - 1,
            start.dayOfMonth,
        ).show()
    }

    val sign = session.tempMoveBy
    if (sign == null) {
        Text("See a temporary no-parking notice? Enter when you must be gone by.")
        OutlinedButton(onClick = { pick() }) { Text("Enter time from sign") }
    } else {
        Text("Must move by ${formatDateTime(sign, zone)}")
        if (postedSooner != null && postedSooner < sign) Text("The posted rules end your stay sooner.")
        OutlinedButton(onClick = { pick() }) { Text("Change time") }
        OutlinedButton(onClick = { onTime(null) }) { Text("Remove temporary sign") }
    }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = "Photo of the temporary sign",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedButton(onClick = {
        val file = newPhotoFile(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
        pending = file.path
        try {
            camera.launch(uri)
        } catch (e: ActivityNotFoundException) {
            pending = null
            error = "No camera app found"
        }
    }) { Text(if (session.tempSignPhoto == null) "Photograph the sign" else "Retake sign photo") }
    error?.let { Text(it) }
}

/**
 * Asks for a date and then a time on [zone]'s clock. Only a time from [earliest] to [latest] is
 * accepted; anything else goes to [onError] and nothing is picked.
 */
fun pickTimeBetween(
    context: Context,
    zone: ZoneId,
    earliest: Instant,
    latest: Instant,
    onPicked: (Instant) -> Unit,
    onError: (String) -> Unit,
) {
    val start = latest.atZone(zone)
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    // The picker counts months from zero.
                    val chosen = LocalDateTime.of(year, month + 1, day, hour, minute).atZone(zone).toInstant()
                    when {
                        chosen < earliest -> onError("That is before you parked.")
                        chosen > latest -> onError("That time hasn't happened yet.")
                        else -> onPicked(chosen)
                    }
                },
                start.hour,
                start.minute,
                false,
            ).show()
        },
        start.year,
        start.monthValue - 1,
        start.dayOfMonth,
    ).show()
}
