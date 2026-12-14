package com.curbspot.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.PlaceKind
import com.curbspot.app.domain.model.SavedPlace
import com.curbspot.app.domain.repository.SavedPlacesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.placesStore by preferencesDataStore("places")

/** Home and Work. One of each, so preferences are enough and the database is left alone. */
@Singleton
class DataStorePlacesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : SavedPlacesRepository {

    private class Keys(kind: PlaceKind) {
        val city = stringPreferencesKey("${kind.name}_city")
        val label = stringPreferencesKey("${kind.name}_label")
        val lat = doublePreferencesKey("${kind.name}_lat")
        val lng = doublePreferencesKey("${kind.name}_lng")
    }

    override val places: Flow<List<SavedPlace>> = context.placesStore.data.map { values ->
        PlaceKind.entries.mapNotNull { kind ->
            val keys = Keys(kind)
            SavedPlace(
                kind = kind,
                cityId = values[keys.city] ?: return@mapNotNull null,
                label = values[keys.label] ?: return@mapNotNull null,
                location = GeoPoint(
                    values[keys.lat] ?: return@mapNotNull null,
                    values[keys.lng] ?: return@mapNotNull null,
                ),
            )
        }
    }

    override suspend fun save(place: SavedPlace) {
        val keys = Keys(place.kind)
        context.placesStore.edit {
            it[keys.city] = place.cityId
            it[keys.label] = place.label
            it[keys.lat] = place.location.lat
            it[keys.lng] = place.location.lng
        }
    }

    override suspend fun clear(kind: PlaceKind) {
        val keys = Keys(kind)
        context.placesStore.edit {
            it.remove(keys.city)
            it.remove(keys.label)
            it.remove(keys.lat)
            it.remove(keys.lng)
        }
    }
}
