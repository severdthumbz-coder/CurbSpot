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
import kotlinx.coroutines.delay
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

/**
 * Both styles follow a car navigation display: roads stand out on a quiet ground, buildings and
 * parks show, and hospitals, sights, government and shops each have their own label colour.
 */
private const val NIGHT_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#1b1d22"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#f1f3f5"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#0e0f12"},{"weight":4}]},
 {"featureType":"administrative","elementType":"geometry.stroke","stylers":[{"color":"#3a404a"}]},
 {"featureType":"administrative.neighborhood","elementType":"labels.text.fill","stylers":[{"color":"#e6e8eb"}]},
 {"featureType":"landscape.natural","elementType":"geometry","stylers":[{"color":"#1b1d22"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.fill","stylers":[{"color":"#3a392d"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.stroke","stylers":[{"color":"#4d4c3b"}]},
 {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#262a31"}]},
 {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1e4a37"}]},
 {"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#8fd1b0"}]},
 {"featureType":"poi.medical","elementType":"geometry","stylers":[{"color":"#5b2a3c"}]},
 {"featureType":"poi.medical","elementType":"labels.text.fill","stylers":[{"color":"#ff7b8a"}]},
 {"featureType":"poi.school","elementType":"geometry","stylers":[{"color":"#44382a"}]},
 {"featureType":"poi.attraction","elementType":"labels.text.fill","stylers":[{"color":"#c9a6ff"}]},
 {"featureType":"poi.government","elementType":"labels.text.fill","stylers":[{"color":"#86c4ff"}]},
 {"featureType":"poi.business","elementType":"labels.text.fill","stylers":[{"color":"#f1f3f5"}]},
 {"featureType":"poi.sports_complex","elementType":"geometry","stylers":[{"color":"#1e4a37"}]},
 {"featureType":"road","elementType":"geometry.fill","stylers":[{"color":"#4a5b6c"}]},
 {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#101216"}]},
 {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#ffffff"}]},
 {"featureType":"road.arterial","elementType":"geometry.fill","stylers":[{"color":"#5d7385"}]},
 {"featureType":"road.highway","elementType":"geometry.fill","stylers":[{"color":"#7a8f9f"}]},
 {"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#101216"}]},
 {"featureType":"transit.line","elementType":"geometry","stylers":[{"color":"#3d4f6b"}]},
 {"featureType":"transit.station","elementType":"geometry","stylers":[{"color":"#34465f"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#16304e"}]},
 {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#7a9cc4"}]}
]"""

/**
 * Zoomed right in on a curb, the flat colours above hide the buildings and the street edge. Light
 * mode uses Google's own drawing there; dark mode gets sharper building outlines.
 */
private const val CLOSE_NIGHT_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#1d2430"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#f1f3f5"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#0e0f12"},{"weight":4}]},
 {"featureType":"administrative","elementType":"geometry.stroke","stylers":[{"color":"#3a404a"}]},
 {"featureType":"administrative.neighborhood","elementType":"labels.text.fill","stylers":[{"color":"#e6e8eb"}]},
 {"featureType":"landscape.natural","elementType":"geometry","stylers":[{"color":"#1d2430"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.fill","stylers":[{"color":"#2c3649"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.stroke","stylers":[{"color":"#8496b0"},{"weight":1.2}]},
 {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#262a31"}]},
 {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1e4a37"}]},
 {"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#8fd1b0"}]},
 {"featureType":"poi.medical","elementType":"geometry","stylers":[{"color":"#5b2a3c"}]},
 {"featureType":"poi.medical","elementType":"labels.text.fill","stylers":[{"color":"#ff7b8a"}]},
 {"featureType":"poi.school","elementType":"geometry","stylers":[{"color":"#44382a"}]},
 {"featureType":"poi.attraction","elementType":"labels.text.fill","stylers":[{"color":"#c9a6ff"}]},
 {"featureType":"poi.government","elementType":"labels.text.fill","stylers":[{"color":"#86c4ff"}]},
 {"featureType":"poi.business","elementType":"labels.text.fill","stylers":[{"color":"#f1f3f5"}]},
 {"featureType":"poi.sports_complex","elementType":"geometry","stylers":[{"color":"#1e4a37"}]},
 {"featureType":"road","elementType":"geometry.fill","stylers":[{"color":"#4a5b6c"}]},
 {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#101216"}]},
 {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#ffffff"}]},
 {"featureType":"road.arterial","elementType":"geometry.fill","stylers":[{"color":"#5d7385"}]},
 {"featureType":"road.highway","elementType":"geometry.fill","stylers":[{"color":"#7a8f9f"}]},
 {"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#101216"}]},
 {"featureType":"transit.line","elementType":"geometry","stylers":[{"color":"#3d4f6b"}]},
 {"featureType":"transit.station","elementType":"geometry","stylers":[{"color":"#34465f"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#16304e"}]},
 {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#7a9cc4"}]}
]"""

private const val DAY_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#dfe0e0"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#1c1e21"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#ffffff"},{"weight":3}]},
 {"featureType":"administrative","elementType":"geometry.stroke","stylers":[{"color":"#c2c5c8"}]},
 {"featureType":"administrative.neighborhood","elementType":"labels.text.fill","stylers":[{"color":"#2b2d31"}]},
 {"featureType":"landscape.natural","elementType":"geometry","stylers":[{"color":"#dfe0e0"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.fill","stylers":[{"color":"#d1d2d2"}]},
 {"featureType":"landscape.man_made","elementType":"geometry.stroke","stylers":[{"color":"#bfc2c4"}]},
 {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#d6d8d8"}]},
 {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#b9d99d"}]},
 {"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#3f7a3a"}]},
 {"featureType":"poi.medical","elementType":"geometry","stylers":[{"color":"#efd3db"}]},
 {"featureType":"poi.medical","elementType":"labels.text.fill","stylers":[{"color":"#b3263f"}]},
 {"featureType":"poi.school","elementType":"geometry","stylers":[{"color":"#ecdfc9"}]},
 {"featureType":"poi.attraction","elementType":"labels.text.fill","stylers":[{"color":"#6a3fb3"}]},
 {"featureType":"poi.government","elementType":"labels.text.fill","stylers":[{"color":"#2a4aa0"}]},
 {"featureType":"poi.business","elementType":"labels.text.fill","stylers":[{"color":"#1c1e21"}]},
 {"featureType":"poi.sports_complex","elementType":"geometry","stylers":[{"color":"#b9d99d"}]},
 {"featureType":"road","elementType":"geometry.fill","stylers":[{"color":"#ffffff"}]},
 {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#c4c7ca"}]},
 {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#1c1e21"}]},
 {"featureType":"road.arterial","elementType":"geometry.fill","stylers":[{"color":"#fbfaf6"}]},
 {"featureType":"road.highway","elementType":"geometry.fill","stylers":[{"color":"#f4eede"}]},
 {"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#c9c2ac"}]},
 {"featureType":"transit.line","elementType":"geometry","stylers":[{"color":"#c3c9d6"}]},
 {"featureType":"transit.station","elementType":"geometry","stylers":[{"color":"#cdd3df"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#a9c1ea"}]},
 {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#4a6a9c"}]}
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
    /** Live traffic on the roads. The Maps SDK includes it at no extra charge. */
    traffic: Boolean = false,
    /** When set, tapping the pushpin offers "Park here" once the map is zoomed in. */
    onParkHere: (() -> Unit)? = null,
    /** While following, tilt the map and turn it so the road ahead is up, like a navigation view. */
    driveView: Boolean = false,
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
        val update = if (driveView) {
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(follow.toLatLng())
                    .zoom(if (wasFollowing) camera.position.zoom else DRIVE_ZOOM)
                    .tilt(DRIVE_TILT)
                    // Standing still gives no heading, so the view keeps the way it was turned.
                    .bearing(userHeading?.toFloat() ?: camera.position.bearing)
                    .build(),
            )
        } else if (wasFollowing) {
            CameraUpdateFactory.newLatLng(follow.toLatLng())
        } else {
            CameraUpdateFactory.newLatLngZoom(follow.toLatLng(), FOLLOW_ZOOM)
        }
        wasFollowing = true
        camera.animate(update, FOLLOW_MILLIS)
    }
    // When the drive ends, turn the map back to north-up and flat.
    LaunchedEffect(driveView) {
        if (!driveView && (camera.position.tilt > 0f || camera.position.bearing != 0f)) {
            camera.animate(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(camera.position).tilt(0f).bearing(0f).build(),
                ),
                FOLLOW_MILLIS,
            )
        }
    }
    val panned by rememberUpdatedState(onUserPan)
    LaunchedEffect(camera) {
        snapshotFlow { camera.isMoving && camera.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE }
            .collect { if (it) panned() }
    }
    val pin = remember { ContextCompat.getDrawable(context, R.drawable.ic_pushpin)!!.toBitmap() }
    val flag = remember { ContextCompat.getDrawable(context, R.drawable.ic_destination)!!.toBitmap() }

    val closeUp = zoom >= CLOSE_UP_ZOOM
    // A map that never draws leaves a blank card; say so instead, after a fair wait.
    var mapLoaded by remember { mutableStateOf(false) }
    var gaveUp by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LOAD_WAIT_MILLIS)
        if (!mapLoaded) gaveUp = true
    }

    Box(modifier) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            onMapLoaded = {
                mapLoaded = true
                gaveUp = false
            },
            properties = MapProperties(
                mapStyleOptions = when {
                    closeUp && !dark -> null
                    closeUp -> MapStyleOptions(CLOSE_NIGHT_STYLE)
                    dark -> MapStyleOptions(NIGHT_STYLE)
                    else -> MapStyleOptions(DAY_STYLE)
                },
                isTrafficEnabled = traffic,
            ),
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
                // On a turned map the picture is drawn relative to the screen: the car points up.
                val shown = if (driveView && follow != null) {
                    userHeading?.let { it - camera.position.bearing }
                } else {
                    userHeading
                }
                VehicleMarker(userLocation, vehicle, userHeading, "You are here", viewHeading = shown)
            } else if (userLocation != null) {
                Marker(
                    state = rememberUpdatedMarkerState(position = userLocation.toLatLng()),
                    title = "You are here",
                    snippet = if (onParkHere != null && camera.position.zoom >= PARK_HERE_ZOOM) {
                        "Tap here to park here"
                    } else {
                        null
                    },
                    onInfoWindowClick = { onParkHere?.invoke() },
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
        if (BuildConfig.HAS_MAPS_KEY && gaveUp && !mapLoaded) {
            Surface(Modifier.align(Alignment.Center).padding(16.dp)) {
                Text(
                    "The map didn't load. Check your connection and reopen this screen. " +
                        "If it keeps happening, Google may not be accepting this build's Maps key.",
                    Modifier.padding(12.dp),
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
private const val CLOSE_UP_ZOOM = 18f
private const val PARK_HERE_ZOOM = 16.5f
private const val FOLLOW_ZOOM = 17f
private const val DRIVE_ZOOM = 18f
private const val DRIVE_TILT = 55f
private const val FOLLOW_MILLIS = 600
private const val LOAD_WAIT_MILLIS = 10_000L

/** Close enough to tell one end of a block, and one curb, from the other. */
const val CURB_ZOOM = 19f
