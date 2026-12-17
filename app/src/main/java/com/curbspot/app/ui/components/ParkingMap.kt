package com.curbspot.app.ui.components

import com.curbspot.app.domain.model.StreetSide
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.curbspot.app.BuildConfig
import com.curbspot.app.R
import com.curbspot.app.domain.logic.AvailabilityEstimator
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveSpace
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.ui.theme.LocalDarkTheme
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState

private const val NIGHT_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#1c2634"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#b8c3d1"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#141c27"},{"weight":3}]},
 {"featureType":"landscape.natural","elementType":"geometry","stylers":[{"color":"#1c2634"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.fill","stylers":[{"color":"#2c394c"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.stroke","stylers":[{"color":"#3a495f"}]},
 {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#243245"}]},
 {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1f3b34"}]},
 {"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#8fc4b0"}]},
 {"featureType":"road","elementType":"geometry.fill","stylers":[{"color":"#46536a"}]},
 {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#131a24"}]},
 {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#d3dbe6"}]},
 {"featureType":"road.arterial","elementType":"geometry.fill","stylers":[{"color":"#51607a"}]},
 {"featureType":"road.highway","elementType":"geometry.fill","stylers":[{"color":"#7a6a50"}]},
 {"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#2a2418"}]},
 {"featureType":"transit.line","elementType":"geometry","stylers":[{"color":"#3d4f6b"}]},
 {"featureType":"transit.station","elementType":"geometry","stylers":[{"color":"#34465f"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#12233a"}]},
 {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#6f8fb5"}]}
]"""

private fun GeoPoint.toLatLng() = LatLng(lat, lng)

/** A saved location drawn on the map. */
data class MapPin(
    val id: Long,
    val point: GeoPoint,
    val title: String,
    val heading: Double? = null,
    val side: StreetSide? = null,
)

/**
 * @param target where the camera points; it moves only when this value changes.
 * @param userLocation drawn as a pushpin.
 * @param carLocation drawn as a marker for "find my car".
 */
@Composable
fun ParkingMap(
    target: GeoPoint,
    modifier: Modifier = Modifier,
    userLocation: GeoPoint? = null,
    reports: List<StreetReport> = emptyList(),
    carLocation: GeoPoint? = null,
    interactive: Boolean = true,
    onReportClick: (StreetReport) -> Unit = {},
    pins: List<MapPin> = emptyList(),
    onPinClick: (Long) -> Unit = {},
    zoom: Float = ZOOM,
    carHeading: Double? = null,
    carSide: StreetSide? = null,
    destination: GeoPoint? = null,
    destinationTitle: String = "",
    /** While set, the map moves with this point, until the driver drags it away. */
    follow: GeoPoint? = null,
    onUserPan: () -> Unit = {},
    /** While driving, the chosen vehicle stands in for the pushpin and points this way. */
    driving: Boolean = false,
    userHeading: Double? = null,
    /** Metered spaces with a live sensor, drawn as dots: green when vacant, grey when taken. */
    meters: List<LiveSpace> = emptyList(),
) {
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val vehicle = LocalVehicleType.current
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(target.toLatLng(), zoom)
    }
    LaunchedEffect(target) {
        camera.position = CameraPosition.fromLatLngZoom(target.toLatLng(), zoom)
    }
    var wasFollowing by remember { mutableStateOf(false) }
    LaunchedEffect(follow) {
        if (follow == null) {
            wasFollowing = false
            return@LaunchedEffect
        }
        // Zoom in once on setting off, then leave the zoom as the driver has it.
        val update = if (wasFollowing) {
            CameraUpdateFactory.newLatLng(follow.toLatLng())
        } else {
            CameraUpdateFactory.newLatLngZoom(follow.toLatLng(), FOLLOW_ZOOM)
        }
        wasFollowing = true
        camera.animate(update, FOLLOW_MILLIS)
    }
    val panned by rememberUpdatedState(onUserPan)
    LaunchedEffect(camera) {
        snapshotFlow { camera.isMoving && camera.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE }
            .collect { if (it) panned() }
    }
    val pin = remember { ContextCompat.getDrawable(context, R.drawable.ic_pushpin)!!.toBitmap() }
    val flag = remember { ContextCompat.getDrawable(context, R.drawable.ic_destination)!!.toBitmap() }

    Box(modifier) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            properties = MapProperties(mapStyleOptions = if (dark) MapStyleOptions(NIGHT_STYLE) else null),
            uiSettings = MapUiSettings(
                zoomControlsEnabled = interactive,
                scrollGesturesEnabled = interactive,
                zoomGesturesEnabled = interactive,
                myLocationButtonEnabled = false,
                mapToolbarEnabled = false,
                // The vehicle picture is drawn for a north-up map.
                rotationGesturesEnabled = interactive && vehicle == null,
            ),
        ) {
            TrafficArrowLayer(camera)
            if (meters.isNotEmpty()) {
                val vacantDot = remember { dot(context, VACANT_COLOR) }
                val takenDot = remember { dot(context, TAKEN_COLOR) }
                meters.forEach { space ->
                    key(space.id) {
                        Marker(
                            state = rememberUpdatedMarkerState(position = space.location.toLatLng()),
                            title = if (space.vacant) "Vacant metered space" else "Occupied metered space",
                            icon = BitmapDescriptorFactory.fromBitmap(if (space.vacant) vacantDot else takenDot),
                            anchor = Offset(0.5f, 0.5f),
                            zIndex = if (space.vacant) 0.5f else 0.4f,
                        )
                    }
                }
            }
            reports.forEach { report ->
                val spots = report.estimate.totalSpots
                Marker(
                    state = rememberUpdatedMarkerState(position = report.segment.location.toLatLng()),
                    title = report.segment.displayName,
                    snippet = "$spots spots estimated",
                    icon = BitmapDescriptorFactory.defaultMarker(AvailabilityEstimator.markerHue(spots)),
                    onClick = {
                        onReportClick(report)
                        true
                    },
                )
            }
            pins.forEach { savedPin ->
                key(savedPin.id) {
                    if (vehicle != null) {
                        val (point, heading) = rememberParkedPlace(savedPin.point, savedPin.heading, savedPin.side)
                        VehicleMarker(point, vehicle, heading, savedPin.title) {
                            onPinClick(savedPin.id)
                            true
                        }
                    } else Marker(
                        state = rememberUpdatedMarkerState(position = savedPin.point.toLatLng()),
                        title = savedPin.title,
                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE),
                        onClick = {
                            onPinClick(savedPin.id)
                            true
                        },
                    )
                }
            }
            if (destination != null) {
                Marker(
                    state = rememberUpdatedMarkerState(position = destination.toLatLng()),
                    title = destinationTitle,
                    icon = BitmapDescriptorFactory.fromBitmap(flag),
                    anchor = Offset(0.5f, 1f),
                    zIndex = 1f,
                )
            }
            if (userLocation != null && driving && vehicle != null) {
                VehicleMarker(userLocation, vehicle, userHeading, "You are here")
            } else if (userLocation != null) {
                Marker(
                    state = rememberUpdatedMarkerState(position = userLocation.toLatLng()),
                    title = "You are here",
                    icon = BitmapDescriptorFactory.fromBitmap(pin),
                    anchor = Offset(0.5f, 1f),
                    zIndex = 2f,
                )
            }
            if (carLocation != null && vehicle != null) {
                val (point, heading) = rememberParkedPlace(carLocation, carHeading, carSide)
                VehicleMarker(point, vehicle, heading, "Your vehicle")
            } else if (carLocation != null) {
                Marker(
                    state = rememberUpdatedMarkerState(position = carLocation.toLatLng()),
                    title = "Your car",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE),
                )
            }
        }
        if (!BuildConfig.HAS_MAPS_KEY) {
            Surface(Modifier.align(Alignment.Center).padding(16.dp)) {
                Text("Add MAPS_API_KEY to local.properties to see map tiles.", Modifier.padding(12.dp))
            }
        }
    }
}

/** A round dot that stays the same size on screen at every zoom. */
private fun dot(context: Context, color: Int): Bitmap {
    val density = context.resources.displayMetrics.density
    val size = (12 * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val middle = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFFFFFFFF.toInt()
    canvas.drawCircle(middle, middle, middle, paint)
    paint.color = color
    canvas.drawCircle(middle, middle, middle - 2 * density, paint)
    return bitmap
}

private const val VACANT_COLOR = 0xFF2E7D32.toInt()
private const val TAKEN_COLOR = 0xFF757575.toInt()

private const val ZOOM = 15f
private const val FOLLOW_ZOOM = 17f
private const val FOLLOW_MILLIS = 600

/** Close enough to tell one end of a block, and one curb, from the other. */
const val CURB_ZOOM = 19f
