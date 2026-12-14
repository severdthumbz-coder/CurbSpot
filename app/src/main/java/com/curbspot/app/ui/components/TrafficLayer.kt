package com.curbspot.app.ui.components

import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.ParkedPlace
import androidx.compose.runtime.produceState
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.TrafficArrow
import com.curbspot.app.domain.logic.TrafficArrows
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import com.curbspot.app.ui.theme.LocalDarkTheme
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map

/** Provided at the root; null leaves the maps without arrows. */
val LocalTrafficDirections = staticCompositionLocalOf<TrafficDirectionRepository?> { null }

/**
 * Where to draw a parked vehicle. The saved position and estimated heading are used until the
 * street's line arrives, and wherever there is none. Only the picture moves, never what is saved.
 */
@Composable
fun rememberParkedPlace(point: GeoPoint, estimate: Double?, side: StreetSide?): Pair<GeoPoint, Double?> {
    val traffic = LocalTrafficDirections.current
    val place by produceState<ParkedPlace?>(null, traffic, point, estimate, side) {
        value = null
        if (traffic != null && estimate != null) value = traffic.parkedPlace(point, estimate, side)
    }
    return (place?.point ?: point) to (place?.heading ?: estimate)
}

/** Faint arrows along one-way streets, shown once the map is zoomed in to street level. */
@Composable
@GoogleMapComposable
fun TrafficArrowLayer(camera: CameraPositionState) {
    val traffic = LocalTrafficDirections.current ?: return
    var arrows by remember { mutableStateOf(emptyList<TrafficArrow>()) }
    LaunchedEffect(traffic, camera) {
        snapshotFlow { camera.isMoving to camera.position }
            .filterNot { it.first }
            .map { it.second }
            // A moving map would otherwise restart the download before it could finish.
            .distinctUntilChanged { old, new ->
                old.zoom == new.zoom && Geo.distanceMeters(old.target.toPoint(), new.target.toPoint()) < 80
            }
            .collectLatest { position ->
                if (position.zoom < 15.5f) {
                    arrows = emptyList()
                    return@collectLatest
                }
                delay(300)
                val center = position.target.toPoint()
                val radius = if (position.zoom >= 18f) 200 else if (position.zoom >= 17f) 350 else 600
                val spacing = if (position.zoom >= 18f) 35.0 else if (position.zoom >= 17f) 70.0 else 130.0
                arrows = TrafficArrows.arrows(traffic.oneWayStreets(center, radius), spacing, center, 120)
            }
    }
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val icon = remember(dark) { BitmapDescriptorFactory.fromBitmap(trafficArrowBitmap(context, dark)) }
    arrows.forEach { arrow ->
        key(arrow) {
            Marker(
                state = rememberUpdatedMarkerState(position = LatLng(arrow.point.lat, arrow.point.lng)),
                icon = icon,
                anchor = Offset(0.5f, 0.5f),
                flat = true,
                rotation = arrow.heading.toFloat(),
                alpha = 0.45f,
                // A tap on an arrow does nothing.
                onClick = { true },
            )
        }
    }
}

private fun LatLng.toPoint() = GeoPoint(latitude, longitude)

/** An arrow pointing north, to be rotated to the street. */
private fun trafficArrowBitmap(context: Context, dark: Boolean): Bitmap {
    val density = context.resources.displayMetrics.density
    val width = (12 * density).toInt()
    val height = (22 * density).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val middle = width / 2f
    val path = Path().apply {
        moveTo(middle, 0f)
        lineTo(width.toFloat(), 9 * density)
        lineTo(middle + 2 * density, 9 * density)
        lineTo(middle + 2 * density, height.toFloat())
        lineTo(middle - 2 * density, height.toFloat())
        lineTo(middle - 2 * density, 9 * density)
        lineTo(0f, 9 * density)
        close()
    }
    val color = if (dark) 0xFFFFFFFF.toInt() else 0xFF1F2933.toInt()
    Canvas(bitmap).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    return bitmap
}
