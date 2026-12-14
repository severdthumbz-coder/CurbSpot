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
val VehicleType.rearPicture: Int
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
