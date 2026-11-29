@file:Suppress("MagicNumber", "MatchingDeclarationName")

package io.github.mirage.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "mock_settings")

data class MockSettings(
    val intervalMs: Int = 500,
    val accuracyMeters: Float = 10f,
    val altitudeMeters: Double = 0.0,
    val jitterEnabled: Boolean = false,
    val spoofGps: Boolean = true,
    val spoofNetwork: Boolean = false,
    val spoofFused: Boolean = true,
)

class MockSettingsRepository(private val context: Context) {

    private val intervalKey = intPreferencesKey("interval_ms")
    private val accuracyKey = floatPreferencesKey("accuracy_meters")
    private val altitudeKey = doublePreferencesKey("altitude_meters")
    private val jitterKey = booleanPreferencesKey("jitter_enabled")
    private val gpsKey = booleanPreferencesKey("channel_gps")
    private val networkKey = booleanPreferencesKey("channel_network")
    private val fusedKey = booleanPreferencesKey("channel_fused")

    val settings: Flow<MockSettings> = context.settingsStore.data.map(::toSettings)

    suspend fun update(transform: (MockSettings) -> MockSettings) {
        context.settingsStore.edit { preferences ->
            val updated = transform(toSettings(preferences))
            preferences[intervalKey] = updated.intervalMs
            preferences[accuracyKey] = updated.accuracyMeters
            preferences[altitudeKey] = updated.altitudeMeters
            preferences[jitterKey] = updated.jitterEnabled
            preferences[gpsKey] = updated.spoofGps
            preferences[networkKey] = updated.spoofNetwork
            preferences[fusedKey] = updated.spoofFused
        }
    }

    private fun toSettings(preferences: Preferences): MockSettings = MockSettings(
        intervalMs = preferences[intervalKey] ?: 500,
        accuracyMeters = preferences[accuracyKey] ?: 10f,
        altitudeMeters = preferences[altitudeKey] ?: 0.0,
        jitterEnabled = preferences[jitterKey] ?: false,
        spoofGps = preferences[gpsKey] ?: true,
        spoofNetwork = preferences[networkKey] ?: false,
        spoofFused = preferences[fusedKey] ?: true,
    )
}
