package com.curbspot.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.runtime.staticCompositionLocalOf
import com.curbspot.app.R
import com.curbspot.app.domain.logic.VehicleFacing
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.VehicleType

/** The driver's chosen picture, provided at the root so that every map shows the same one. */
val LocalVehicleType = staticCompositionLocalOf<VehicleType?> { null }

/** Null when the side of the street, and so the direction, is unknown. */
val ParkingSession.heading: Double?
    get() = side?.let { VehicleFacing.heading(it, segmentId, facingReversed) }

@get:DrawableRes
val VehicleType.picture: Int
    get() = when (this) {
        VehicleType.SEDAN -> R.drawable.vehicle_sedan
        VehicleType.SUV -> R.drawable.vehicle_suv
        VehicleType.VAN -> R.drawable.vehicle_van
        VehicleType.PICKUP -> R.drawable.vehicle_pickup
        VehicleType.MOTORCYCLE -> R.drawable.vehicle_motorcycle
        VehicleType.MOPED -> R.drawable.vehicle_moped
        VehicleType.BICYCLE -> R.drawable.vehicle_bicycle
        VehicleType.ESCOOTER -> R.drawable.vehicle_escooter
        VehicleType.SPORTS -> R.drawable.vehicle_sports
        VehicleType.BUS -> R.drawable.vehicle_bus
        VehicleType.ELECTRIC_CAR -> R.drawable.vehicle_electric_car
        VehicleType.ELECTRIC_TRUCK -> R.drawable.vehicle_electric_truck
    }

@get:DrawableRes
private val VehicleType.rearPicture: Int
    get() = when (this) {
        VehicleType.SEDAN -> R.drawable.vehicle_sedan_rear
        VehicleType.SUV -> R.drawable.vehicle_suv_rear
        VehicleType.VAN -> R.drawable.vehicle_van_rear
        VehicleType.PICKUP -> R.drawable.vehicle_pickup_rear
        VehicleType.MOTORCYCLE -> R.drawable.vehicle_motorcycle_rear
        VehicleType.MOPED -> R.drawable.vehicle_moped_rear
        VehicleType.BICYCLE -> R.drawable.vehicle_bicycle_rear
        VehicleType.ESCOOTER -> R.drawable.vehicle_escooter_rear
        VehicleType.SPORTS -> R.drawable.vehicle_sports_rear
        VehicleType.BUS -> R.drawable.vehicle_bus_rear
        VehicleType.ELECTRIC_CAR -> R.drawable.vehicle_electric_car_rear
        VehicleType.ELECTRIC_TRUCK -> R.drawable.vehicle_electric_truck_rear
    }

@get:DrawableRes
private val VehicleType.upPicture: Int
    get() = when (this) {
        VehicleType.SEDAN -> R.drawable.vehicle_sedan_up
        VehicleType.SUV -> R.drawable.vehicle_suv_up
        VehicleType.VAN -> R.drawable.vehicle_van_up
        VehicleType.PICKUP -> R.drawable.vehicle_pickup_up
        VehicleType.MOTORCYCLE -> R.drawable.vehicle_motorcycle_up
        VehicleType.MOPED -> R.drawable.vehicle_moped_up
        VehicleType.BICYCLE -> R.drawable.vehicle_bicycle_up
        VehicleType.ESCOOTER -> R.drawable.vehicle_escooter_up
        VehicleType.SPORTS -> R.drawable.vehicle_sports_up
        VehicleType.BUS -> R.drawable.vehicle_bus_up
        VehicleType.ELECTRIC_CAR -> R.drawable.vehicle_electric_car_up
        VehicleType.ELECTRIC_TRUCK -> R.drawable.vehicle_electric_truck_up
    }

@get:DrawableRes
private val VehicleType.downPicture: Int
    get() = when (this) {
        VehicleType.SEDAN -> R.drawable.vehicle_sedan_down
        VehicleType.SUV -> R.drawable.vehicle_suv_down
        VehicleType.VAN -> R.drawable.vehicle_van_down
        VehicleType.PICKUP -> R.drawable.vehicle_pickup_down
        VehicleType.MOTORCYCLE -> R.drawable.vehicle_motorcycle_down
        VehicleType.MOPED -> R.drawable.vehicle_moped_down
        VehicleType.BICYCLE -> R.drawable.vehicle_bicycle_down
        VehicleType.ESCOOTER -> R.drawable.vehicle_escooter_down
        VehicleType.SPORTS -> R.drawable.vehicle_sports_down
        VehicleType.BUS -> R.drawable.vehicle_bus_down
        VehicleType.ELECTRIC_CAR -> R.drawable.vehicle_electric_car_down
        VehicleType.ELECTRIC_TRUCK -> R.drawable.vehicle_electric_truck_down
    }

@get:DrawableRes
private val VehicleType.sidePicture: Int
    get() = when (this) {
        VehicleType.SEDAN -> R.drawable.vehicle_sedan_side
        VehicleType.SUV -> R.drawable.vehicle_suv_side
        VehicleType.VAN -> R.drawable.vehicle_van_side
        VehicleType.PICKUP -> R.drawable.vehicle_pickup_side
        VehicleType.MOTORCYCLE -> R.drawable.vehicle_motorcycle_side
        VehicleType.MOPED -> R.drawable.vehicle_moped_side
        VehicleType.BICYCLE -> R.drawable.vehicle_bicycle_side
        VehicleType.ESCOOTER -> R.drawable.vehicle_escooter_side
        VehicleType.SPORTS -> R.drawable.vehicle_sports_side
        VehicleType.BUS -> R.drawable.vehicle_bus_side
        VehicleType.ELECTRIC_CAR -> R.drawable.vehicle_electric_car_side
        VehicleType.ELECTRIC_TRUCK -> R.drawable.vehicle_electric_truck_side
    }

/** The drawing for one way of facing. Mirroring and tilting are up to the caller. */
@DrawableRes
fun VehicleType.pictureFor(pose: VehicleFacing.Pose): Int = when (pose) {
    VehicleFacing.Pose.ANGLED_FRONT -> picture
    VehicleFacing.Pose.ANGLED_REAR -> rearPicture
    VehicleFacing.Pose.UP -> upPicture
    VehicleFacing.Pose.DOWN -> downPicture
    VehicleFacing.Pose.SIDE -> sidePicture
}
