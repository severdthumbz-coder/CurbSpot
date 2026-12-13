package com.curbspot.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.ui.theme.LocalDarkTheme
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState

private const val NIGHT_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#242f3e"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#a9b4c2"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#242f3e"}]},
 {"featureType":"road","elementType":"geometry","stylers":[{"color":"#38414e"}]},
 {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#746855"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#17263c"}]}
]"""

private fun GeoPoint.toLatLng() = LatLng(lat, lng)

/** A saved location drawn on the map. */
data class MapPin(val id: Long, val point: GeoPoint, val title: String)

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
) {
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(target.toLatLng(), zoom)
    }
    LaunchedEffect(target) {
        camera.position = CameraPosition.fromLatLngZoom(target.toLatLng(), zoom)
    }
    val pin = remember { ContextCompat.getDrawable(context, R.drawable.ic_pushpin)!!.toBitmap() }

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
            ),
        ) {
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
                    Marker(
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
            if (userLocation != null) {
                Marker(
                    state = rememberUpdatedMarkerState(position = userLocation.toLatLng()),
                    title = "You are here",
                    icon = BitmapDescriptorFactory.fromBitmap(pin),
                    anchor = Offset(0.5f, 1f),
                    zIndex = 2f,
                )
            }
            if (carLocation != null) {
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

private const val ZOOM = 15f

/** Close enough to tell one end of a block, and one curb, from the other. */
const val CURB_ZOOM = 19f
