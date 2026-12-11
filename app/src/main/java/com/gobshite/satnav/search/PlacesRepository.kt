package com.gobshite.satnav.search

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.placesStore: DataStore<Preferences> by preferencesDataStore(name = "places")

/** Favourites and recent journeys, stored on the phone only. */
class PlacesRepository(private val context: Context) {
    private val favKey = stringPreferencesKey("favourites")
    private val recentKey = stringPreferencesKey("recents")

    val favourites: Flow<List<Place>> = context.placesStore.data.map { Place.listFromJson(it[favKey]) }
    val recents: Flow<List<Place>> = context.placesStore.data.map { Place.listFromJson(it[recentKey]) }

    suspend fun toggleFavourite(place: Place) {
        context.placesStore.edit { p ->
            val list = Place.listFromJson(p[favKey]).toMutableList()
            val existing = list.indexOfFirst { it.sameAs(place) }
            if (existing >= 0) list.removeAt(existing) else list.add(0, place)
            p[favKey] = Place.listToJson(list)
        }
    }

    suspend fun addRecent(place: Place) {
        context.placesStore.edit { p ->
            val list = Place.listFromJson(p[recentKey]).filterNot { it.sameAs(place) }.toMutableList()
            list.add(0, place)
            p[recentKey] = Place.listToJson(list.take(20))
        }
    }

    suspend fun removeRecent(place: Place) {
        context.placesStore.edit { p ->
            p[recentKey] = Place.listToJson(Place.listFromJson(p[recentKey]).filterNot { it.sameAs(place) })
        }
    }
}
