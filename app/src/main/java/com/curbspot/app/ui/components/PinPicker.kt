package com.curbspot.app.ui.components

import com.curbspot.app.domain.logic.VehicleFacing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.curbspot.app.R
import com.curbspot.app.domain.model.GeoPoint
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.rememberCameraPositionState

/**
 * Full screen so that dragging the map never competes with a scrolling page. The pin stays in the
 * middle and the map moves under it.
 */
@Composable
fun PinPickerDialog(
    start: GeoPoint,
    onPick: (GeoPoint) -> Unit,
    onDismiss: () -> Unit,
    heading: Double? = null,
) {
    val vehicle = LocalVehicleType.current
    var satellite by rememberSaveable { mutableStateOf(false) }
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(start.lat, start.lng), CURB_ZOOM)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Move the map until the pin is on your car", style = MaterialTheme.typography.titleMedium)
                    FilterChip(
                        selected = satellite,
                        onClick = { satellite = !satellite },
                        label = { Text("Satellite") },
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = camera,
                        properties = MapProperties(mapType = if (satellite) MapType.HYBRID else MapType.NORMAL),
                        uiSettings = MapUiSettings(
                            mapToolbarEnabled = false,
                            myLocationButtonEnabled = false,
                            rotationGesturesEnabled = vehicle == null,
                        ),
                    ) { TrafficArrowLayer(camera) }
                    if (vehicle == null) {
                        // Lifted by half its height so the tip marks the centre of the map.
                        Image(
                            painterResource(R.drawable.ic_pushpin),
                            contentDescription = "Your car",
                            modifier = Modifier.align(Alignment.Center).size(48.dp).offset(y = (-24).dp),
                        )
                    } else {
                        val view = heading?.let(VehicleFacing::view)
                            ?: VehicleFacing.View(VehicleFacing.Pose.ANGLED_FRONT)
                        Image(
                            painterResource(vehicle.pictureFor(view.pose)),
                            contentDescription = "Your vehicle",
                            modifier = Modifier.align(Alignment.Center).size(72.dp)
                                .graphicsLayer {
                                    scaleX = if (view.mirrored) -1f else 1f
                                    rotationZ = view.tilt
                                },
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(
                        onClick = {
                            val target = camera.position.target
                            onPick(GeoPoint(target.latitude, target.longitude))
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Use this spot") }
                }
            }
        }
    }
}
