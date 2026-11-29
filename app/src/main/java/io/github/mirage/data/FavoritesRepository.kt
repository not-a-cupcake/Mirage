@file:Suppress("MagicNumber", "MatchingDeclarationName")

package io.github.mirage.data

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.favoritesStore by preferencesDataStore(name = "mirage_favorites")

data class FavoritePoint(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
)

data class MapPosition(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
)

class FavoritesRepository(private val context: Context) {

    val favorites: Flow<List<FavoritePoint>> = context.favoritesStore.data.map { preferences ->
        decodePoints(preferences[FAVORITES_KEY])
    }

    suspend fun add(name: String, latitude: Double, longitude: Double) {
        context.favoritesStore.edit { preferences ->
            val points = decodePoints(preferences[FAVORITES_KEY]).toMutableList()
            val nextId = (points.maxOfOrNull { it.id } ?: 0L) + 1L
            points += FavoritePoint(
                id = nextId,
                name = name.ifBlank { "Point $nextId" },
                latitude = latitude,
                longitude = longitude,
            )
            preferences[FAVORITES_KEY] = encodePoints(points)
        }
    }

    suspend fun remove(id: Long) {
        context.favoritesStore.edit { preferences ->
            val points = decodePoints(preferences[FAVORITES_KEY]).filterNot { it.id == id }
            preferences[FAVORITES_KEY] = encodePoints(points)
        }
    }

    private fun decodePoints(raw: String?): List<FavoritePoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                FavoritePoint(
                    id = item.getLong("id"),
                    name = item.getString("name"),
                    latitude = item.getDouble("lat"),
                    longitude = item.getDouble("lon"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodePoints(points: List<FavoritePoint>): String {
        val array = JSONArray()
        points.forEach { point ->
            array.put(
                JSONObject()
                    .put("id", point.id)
                    .put("name", point.name)
                    .put("lat", point.latitude)
                    .put("lon", point.longitude),
            )
        }
        return array.toString()
    }

    private companion object {
        val FAVORITES_KEY = stringPreferencesKey("favorites_json")
    }
}

class LastPositionRepository(private val context: Context) {

    val position: Flow<MapPosition> = context.favoritesStore.data.map { preferences ->
        MapPosition(
            latitude = preferences[LAST_LATITUDE_KEY] ?: 0.0,
            longitude = preferences[LAST_LONGITUDE_KEY] ?: 0.0,
            zoom = (preferences[LAST_ZOOM_KEY] ?: DEFAULT_ZOOM.toFloat()).toDouble(),
        )
    }

    suspend fun save(latitude: Double, longitude: Double, zoom: Double) {
        context.favoritesStore.edit { preferences ->
            preferences[LAST_LATITUDE_KEY] = latitude
            preferences[LAST_LONGITUDE_KEY] = longitude
            preferences[LAST_ZOOM_KEY] = zoom.toFloat()
        }
    }

    private companion object {
        const val DEFAULT_ZOOM = 14.0
        val LAST_LATITUDE_KEY = doublePreferencesKey("last_latitude")
        val LAST_LONGITUDE_KEY = doublePreferencesKey("last_longitude")
        val LAST_ZOOM_KEY = floatPreferencesKey("last_zoom")
    }
}
