package com.curbspot.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import com.curbspot.app.domain.logic.VehicleFacing
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.VehicleType
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberUpdatedMarkerState

private const val VEHICLE_DP = 64
private const val ARROW_DP = 96

/**
 * The vehicle picture drawn for its direction, with an arrow ahead of it giving the exact heading.
 */
@Composable
@GoogleMapComposable
fun VehicleMarker(
    point: GeoPoint,
    type: VehicleType,
    heading: Double?,
    title: String,
    onClick: () -> Boolean = { false },
) {
    val context = LocalContext.current
    val position = LatLng(point.lat, point.lng)
    val view = heading?.let(VehicleFacing::view) ?: VehicleFacing.View(VehicleFacing.Pose.ANGLED_FRONT)
    // Tilting is done by the marker, so a small change of heading does not redraw the bitmap.
    val picture = remember(type, view.pose, view.mirrored) { vehicleBitmap(context, type, view) }
    if (heading != null) {
        val arrow = remember { arrowBitmap(context) }
        Marker(
            state = rememberUpdatedMarkerState(position = position),
            icon = BitmapDescriptorFactory.fromBitmap(arrow),
            anchor = Offset(0.5f, 0.5f),
            flat = true,
            rotation = heading.toFloat(),
            zIndex = 2f,
            onClick = { onClick() },
        )
    }
    Marker(
        state = rememberUpdatedMarkerState(position = position),
        title = title,
        icon = BitmapDescriptorFactory.fromBitmap(picture),
        anchor = Offset(0.5f, 0.5f),
        rotation = view.tilt,
        zIndex = 3f,
        onClick = { onClick() },
    )
}

private fun vehicleBitmap(context: Context, type: VehicleType, view: VehicleFacing.View): Bitmap {
    val size = (VEHICLE_DP * context.resources.displayMetrics.density).toInt()
    val source = BitmapFactory.decodeResource(context.resources, type.pictureFor(view.pose))
    val scaled = Bitmap.createScaledBitmap(source, size, size, true)
    if (!view.mirrored) return scaled
    val flip = Matrix().apply { preScale(-1f, 1f) }
    return Bitmap.createBitmap(scaled, 0, 0, size, size, flip, true)
}

/** A chevron at the top of an otherwise clear square, so rotating it circles the vehicle. */
private fun arrowBitmap(context: Context): Bitmap {
    val density = context.resources.displayMetrics.density
    val size = (ARROW_DP * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val middle = size / 2f
    val path = Path().apply {
        moveTo(middle, density)
        lineTo(middle + 10 * density, 15 * density)
        lineTo(middle - 10 * density, 15 * density)
        close()
    }
    val canvas = Canvas(bitmap)
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1565C0.toInt() })
    canvas.drawPath(
        path,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        },
    )
    return bitmap
}
