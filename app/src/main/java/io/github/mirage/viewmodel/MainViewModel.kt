@file:Suppress("MagicNumber", "ReturnCount", "InjectDispatcher", "MatchingDeclarationName", "TooManyFunctions")

package io.github.mirage.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import io.github.mirage.R
import io.github.mirage.data.FavoritePoint
import io.github.mirage.data.FavoritesRepository
import io.github.mirage.data.LastPositionRepository
import io.github.mirage.data.MapPosition
import io.github.mirage.data.MockSettings
import io.github.mirage.data.MockSettingsRepository
import io.github.mirage.service.MockLocationService
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray

/** One-shot message shown to the user as a snackbar. */
enum class UiMessage(val titleRes: Int) {
    LOCATION_UNAVAILABLE(R.string.message_location_unavailable),
    START_FAILED(R.string.message_start_failed),
}

data class SearchResult(
    val title: String,
    val subtitle: String?,
    val latitude: Double,
    val longitude: Double,
)

data class SearchState(
    val loading: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val failed: Boolean = false,
)

data class RealPosition(
    val latitude: Double,
    val longitude: Double,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = MockSettingsRepository(application)
    private val favoritesRepository = FavoritesRepository(application)
    private val lastPositionRepository = LastPositionRepository(application)

    val settings: StateFlow<MockSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, MockSettings())

    val favorites: StateFlow<List<FavoritePoint>> = favoritesRepository.favorites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _mapPosition = MutableStateFlow<MapPosition?>(null)

    /** Last map position; kept in memory so it survives rotation and is persisted for next launch. */
    val mapPosition: StateFlow<MapPosition?> = _mapPosition.asStateFlow()

    private val searchQuery = MutableStateFlow("")
    val query: StateFlow<String> = searchQuery.asStateFlow()

    val searchState: StateFlow<SearchState> = searchQuery
        .debounce(SEARCH_DEBOUNCE_MS)
        .filter { it.isNotBlank() }
        .flatMapLatest { currentQuery -> searchFlow(currentQuery) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchState())

    private val _realPosition = MutableStateFlow<RealPosition?>(null)
    val realPosition: StateFlow<RealPosition?> = _realPosition.asStateFlow()

    private val _locating = MutableStateFlow(false)
    val locating: StateFlow<Boolean> = _locating.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val spoofTarget = MutableStateFlow<Pair<Double, Double>?>(null)

    init {
        viewModelScope.launch {
            val saved = lastPositionRepository.position.first()
            if (_mapPosition.value == null) _mapPosition.value = saved
        }
        viewModelScope.launch {
            spoofTarget
                .debounce(TARGET_DEBOUNCE_MS)
                .filterNotNull()
                .collect { (latitude, longitude) ->
                    if (MockLocationService.state.value.isActive) {
                        MockLocationService.start(getApplication(), latitude, longitude)
                    }
                }
        }
    }

    fun onQueryChange(value: String) {
        searchQuery.value = value
    }

    fun clearQuery() {
        searchQuery.value = ""
    }

    fun updateSpoofTarget(latitude: Double, longitude: Double) {
        spoofTarget.value = latitude to longitude
    }

    fun startSpoofing(latitude: Double, longitude: Double) {
        MockLocationService.start(getApplication<Application>(), latitude, longitude)
            .onFailure { _message.value = UiMessage.START_FAILED }
    }

    fun stopSpoofing() {
        MockLocationService.stop(getApplication())
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun updateSettings(transform: (MockSettings) -> MockSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    fun addFavorite(name: String, latitude: Double, longitude: Double) {
        viewModelScope.launch { favoritesRepository.add(name, latitude, longitude) }
    }

    fun removeFavorite(id: Long) {
        viewModelScope.launch { favoritesRepository.remove(id) }
    }

    fun saveMapPosition(latitude: Double, longitude: Double, zoom: Double) {
        _mapPosition.value = MapPosition(latitude, longitude, zoom)
        viewModelScope.launch { lastPositionRepository.save(latitude, longitude, zoom) }
    }

    fun locateMe() {
        if (_locating.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _locating.value = true
            try {
                val found = findRealLocation()
                if (found != null) {
                    _realPosition.value = RealPosition(found.latitude, found.longitude)
                } else {
                    _message.value = UiMessage.LOCATION_UNAVAILABLE
                }
            } finally {
                _locating.value = false
            }
        }
    }

    fun consumeRealPosition() {
        _realPosition.value = null
    }

    /** Tries Google Play services first, then falls back to the platform location providers. */
    @SuppressLint("MissingPermission")
    private fun findRealLocation(): Location? {
        val cancellation = CancellationTokenSource()
        val context = getApplication<Application>()
        val fused = runCatching {
            Tasks.await(
                LocationServices.getFusedLocationProviderClient(context)
                    .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token),
                LOCATION_TIMEOUT_SECONDS,
                TimeUnit.SECONDS,
            )
        }.getOrNull()
        if (fused != null) return fused
        runCatching { cancellation.cancel() }
        return bestKnownLocation()
    }

    @SuppressLint("MissingPermission")
    private fun bestKnownLocation(): Location? {
        val manager = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = runCatching { manager.allProviders }.getOrDefault(emptyList())
        return providers
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private fun searchFlow(currentQuery: String) = flow {
        emit(SearchState(loading = true))
        val outcome = runCatching { searchPlaces(currentQuery) }
        emit(
            SearchState(
                loading = false,
                results = outcome.getOrDefault(emptyList()),
                failed = outcome.isFailure,
            ),
        )
    }.flowOn(Dispatchers.IO)

    private fun searchPlaces(query: String): List<SearchResult> {
        parseCoordinates(query)?.let { (latitude, longitude) ->
            return listOf(
                SearchResult(
                    title = COORDINATE_FORMAT.format(Locale.US, latitude, longitude),
                    subtitle = null,
                    latitude = latitude,
                    longitude = longitude,
                ),
            )
        }
        return fetchNominatimResults(query)
    }

    private fun fetchNominatimResults(query: String): List<SearchResult> {
        val connection = URL(NOMINATIM_ENDPOINT + URLEncoder.encode(query, "UTF-8"))
            .openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", NOMINATIM_USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseNominatimResponse(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseNominatimResponse(body: String): List<SearchResult> {
        val array = JSONArray(body)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val displayName = item.optString("display_name")
            SearchResult(
                title = displayName.substringBefore(',').trim(),
                subtitle = displayName.substringAfter(',').trim(),
                latitude = item.getString("lat").toDouble(),
                longitude = item.getString("lon").toDouble(),
            )
        }
    }

    private fun parseCoordinates(raw: String): Pair<Double, Double>? {
        val match = COORDINATE_PATTERN.find(raw.trim()) ?: return null
        val latitude = match.groupValues[1].toDoubleOrNull() ?: return null
        val longitude = match.groupValues[2].toDoubleOrNull() ?: return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return latitude to longitude
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 400L
        private const val TARGET_DEBOUNCE_MS = 300L
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val LOCATION_TIMEOUT_SECONDS = 5L
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val NOMINATIM_ENDPOINT = "https://nominatim.openstreetmap.org/search?format=json&limit=5&q="
        private const val NOMINATIM_USER_AGENT = "Mirage-Android"
        private const val COORDINATE_FORMAT = "%.5f, %.5f"
        private val COORDINATE_PATTERN = Regex("""^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,\s]\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")
    }
}
