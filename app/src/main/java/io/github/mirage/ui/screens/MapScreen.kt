@file:Suppress("MagicNumber", "LongMethod", "LongParameterList", "TooManyFunctions", "LargeClass", "MatchingDeclarationName", "ReturnCount")

package io.github.mirage.ui.screens

import android.Manifest
import android.app.AppOpsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mirage.R
import io.github.mirage.data.FavoritePoint
import io.github.mirage.data.MockSettings
import io.github.mirage.service.MockLocationService
import io.github.mirage.viewmodel.MainViewModel
import io.github.mirage.viewmodel.SearchResult
import io.github.mirage.viewmodel.SearchState
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import java.util.Locale
import kotlin.math.roundToInt

enum class SpoofChannel { GPS, NETWORK, FUSED }

/** Warning shown inside the bottom card while spoofing is on but has no effect. */
private enum class SpoofWarning(val titleRes: Int) {
    NO_CHANNEL(R.string.warning_no_channel),
    NOT_GRANTED(R.string.warning_not_granted),
}

private const val MIN_ZOOM_LEVEL = 3.0
private const val MAX_ZOOM_LEVEL = 20.0
private const val DEFAULT_ZOOM = 14.0
private const val COORDINATE_FORMAT = "%.5f, %.5f"

private const val MIN_INTERVAL_MS = 200
private const val MAX_INTERVAL_MS = 5000
private const val INTERVAL_SLIDER_STEPS = 47
private const val MIN_ACCURACY_METERS = 1f
private const val MAX_ACCURACY_METERS = 50f
private const val ACCURACY_SLIDER_STEPS = 48
private const val MIN_ALTITUDE_METERS = -1000
private const val MAX_ALTITUDE_METERS = 9000

private val REQUIRED_LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

@Composable
fun MapScreen(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val searchState by viewModel.searchState.collectAsState()
    val query by viewModel.query.collectAsState()
    val mapPosition by viewModel.mapPosition.collectAsState()
    val realPosition by viewModel.realPosition.collectAsState()
    val locating by viewModel.locating.collectAsState()
    val message by viewModel.message.collectAsState()
    val serviceState by MockLocationService.state.collectAsState()

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val snackbarGapPx = with(LocalDensity.current) { 12.dp.roundToPx() }

    val mapView = remember { MapView(context) }
    var centerLatitude by remember { mutableDoubleStateOf(mapPosition?.latitude ?: 0.0) }
    var centerLongitude by remember { mutableDoubleStateOf(mapPosition?.longitude ?: 0.0) }
    var centerZoom by remember { mutableDoubleStateOf(mapPosition?.zoom ?: DEFAULT_ZOOM) }

    var showFavoritesSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showMockPermissionDialog by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // The action the user asked for is replayed once the permissions come back granted.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val action = pendingAction
        pendingAction = null
        if (action != null && REQUIRED_LOCATION_PERMISSIONS.all { granted[it] == true }) {
            action()
        }
    }

    fun withLocationPermissions(action: () -> Unit) {
        if (hasLocationPermissions(context)) {
            action()
        } else {
            pendingAction = action
            permissionLauncher.launch(requiredPermissions())
        }
    }

    fun flyTo(latitude: Double, longitude: Double) {
        mapView.controller.animateTo(GeoPoint(latitude, longitude))
    }

    fun startSpoofing() {
        if (isMockLocationEnabled(context)) {
            viewModel.startSpoofing(centerLatitude, centerLongitude)
        } else {
            showMockPermissionDialog = true
        }
    }

    fun copyCoordinates() {
        copyToClipboard(context, coordinateText(centerLatitude, centerLongitude))
        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.coordinates_copied)) }
    }

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(context.getString(current.titleRes))
        viewModel.consumeMessage()
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            viewModel.saveMapPosition(centerLatitude, centerLongitude, centerZoom)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(Unit) {
        val saved = viewModel.mapPosition.filterNotNull().first()
        mapView.controller.setCenter(GeoPoint(saved.latitude, saved.longitude))
        mapView.controller.setZoom(saved.zoom)
    }

    LaunchedEffect(realPosition) {
        val position = realPosition ?: return@LaunchedEffect
        mapView.controller.animateTo(GeoPoint(position.latitude, position.longitude))
        viewModel.consumeRealPosition()
    }

    // While spoofing, the crosshair position follows the map so the target tracks every pan.
    LaunchedEffect(serviceState.isActive, centerLatitude, centerLongitude) {
        if (serviceState.isActive) {
            viewModel.updateSpoofTarget(centerLatitude, centerLongitude)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    setTilesScaledToDpi(true)
                    setMinZoomLevel(MIN_ZOOM_LEVEL)
                    setMaxZoomLevel(MAX_ZOOM_LEVEL)
                    overlays.add(
                        MapEventsOverlay(
                            object : MapEventsReceiver {
                                override fun singleTapConfirmedHelper(point: GeoPoint?): Boolean {
                                    point?.let { controller.animateTo(it) }
                                    return false
                                }

                                override fun longPressHelper(point: GeoPoint?): Boolean = false
                            },
                        ),
                    )
                    addMapListener(
                        object : MapListener {
                            override fun onScroll(event: ScrollEvent?): Boolean {
                                if (width > 0 && height > 0) {
                                    centerLatitude = mapCenter.latitude
                                    centerLongitude = mapCenter.longitude
                                }
                                return false
                            }

                            override fun onZoom(event: ZoomEvent?): Boolean {
                                centerZoom = zoomLevelDouble
                                return false
                            }
                        },
                    )
                    mapPosition?.let { saved ->
                        controller.setCenter(GeoPoint(saved.latitude, saved.longitude))
                        controller.setZoom(saved.zoom)
                    }
                }
            },
            update = { },
        )

        Icon(
            painter = painterResource(R.drawable.ic_crosshair),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.Center)
                .size(44.dp),
            tint = Color.Unspecified,
        )

        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .navigationBarsPadding()
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MapFab(Icons.Filled.Add, stringResource(R.string.cd_zoom_in)) { mapView.controller.zoomIn() }
            MapFab(Icons.Filled.Remove, stringResource(R.string.cd_zoom_out)) { mapView.controller.zoomOut() }
            MapFab(Icons.Filled.MyLocation, stringResource(R.string.cd_my_location), busy = locating) {
                withLocationPermissions { viewModel.locateMe() }
            }
            MapFab(Icons.Filled.Star, stringResource(R.string.cd_favorites)) { showFavoritesSheet = true }
            MapFab(Icons.Filled.Settings, stringResource(R.string.cd_settings)) { showSettingsSheet = true }
        }

        SearchPanel(
            modifier = Modifier.align(Alignment.TopCenter),
            query = query,
            searchState = searchState,
            onQueryChange = viewModel::onQueryChange,
            onPick = { result ->
                flyTo(result.latitude, result.longitude)
                viewModel.clearQuery()
            },
        )

        BottomCard(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { bottomBarHeightPx = it.height },
            spoofing = serviceState.isActive,
            warning = when {
                !serviceState.isActive -> null
                serviceState.selectedChannels == 0 -> SpoofWarning.NO_CHANNEL
                serviceState.activeChannels == 0 -> SpoofWarning.NOT_GRANTED
                else -> null
            },
            spoofedLatitude = serviceState.latitude,
            spoofedLongitude = serviceState.longitude,
            latitude = centerLatitude,
            longitude = centerLongitude,
            onCopy = { copyCoordinates() },
            onNullIsland = { flyTo(0.0, 0.0) },
            onManualInput = { showManualDialog = true },
            onWarningClick = {
                if (serviceState.selectedChannels == 0) {
                    showSettingsSheet = true
                } else {
                    showMockPermissionDialog = true
                }
            },
            onToggleSpoofing = {
                if (serviceState.isActive) {
                    viewModel.stopSpoofing()
                } else {
                    withLocationPermissions { startSpoofing() }
                }
            },
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .offset { IntOffset(0, -(bottomBarHeightPx + snackbarGapPx)) },
        )
    }

    if (showFavoritesSheet) {
        FavoritesSheet(
            favorites = favorites,
            onDismiss = { showFavoritesSheet = false },
            onPick = { point ->
                flyTo(point.latitude, point.longitude)
                showFavoritesSheet = false
            },
            onDelete = { point -> viewModel.removeFavorite(point.id) },
            onSave = { name -> viewModel.addFavorite(name, centerLatitude, centerLongitude) },
        )
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settings = settings,
            onDismiss = { showSettingsSheet = false },
            onIntervalChange = { value -> viewModel.updateSettings { it.copy(intervalMs = value) } },
            onAccuracyChange = { value -> viewModel.updateSettings { it.copy(accuracyMeters = value) } },
            onAltitudeChange = { value -> viewModel.updateSettings { it.copy(altitudeMeters = value) } },
            onJitterChange = { value -> viewModel.updateSettings { it.copy(jitterEnabled = value) } },
            onChannelChange = { channel, enabled -> viewModel.updateSettings { it.withChannel(channel, enabled) } },
        )
    }

    if (showManualDialog) {
        ManualCoordinatesDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { latitude, longitude ->
                flyTo(latitude, longitude)
                showManualDialog = false
            },
        )
    }

    if (showMockPermissionDialog) {
        MockLocationDialog(
            onDismiss = { showMockPermissionDialog = false },
            onOpenSettings = {
                showMockPermissionDialog = false
                openDeveloperSettings(context)
            },
        )
    }
}

@Composable
private fun MapFab(icon: ImageVector, description: String, busy: Boolean = false, onClick: () -> Unit) {
    SmallFloatingActionButton(onClick = onClick) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(imageVector = icon, contentDescription = description)
        }
    }
}

@Composable
private fun SearchPanel(
    modifier: Modifier = Modifier,
    query: String,
    searchState: SearchState,
    onQueryChange: (String) -> Unit,
    onPick: (SearchResult) -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
        ) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(text = stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        searchState.loading -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                        query.isNotEmpty() -> IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }

        val showResults = query.isNotBlank() &&
            (searchState.loading || searchState.results.isNotEmpty() || searchState.failed)
        if (showResults) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
            ) {
                when {
                    searchState.loading -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(text = stringResource(R.string.search_searching), style = MaterialTheme.typography.bodyMedium)
                    }
                    searchState.results.isEmpty() -> Text(
                        text = stringResource(if (searchState.failed) R.string.search_failed else R.string.search_empty),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Column(
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        searchState.results.forEach { result ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(result) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (result.subtitle == null) Icons.Filled.MyLocation else Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = result.subtitle ?: stringResource(R.string.search_direct_coordinates),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomCard(
    modifier: Modifier = Modifier,
    spoofing: Boolean,
    warning: SpoofWarning?,
    spoofedLatitude: Double,
    spoofedLongitude: Double,
    latitude: Double,
    longitude: Double,
    onCopy: () -> Unit,
    onNullIsland: () -> Unit,
    onManualInput: () -> Unit,
    onWarningClick: () -> Unit,
    onToggleSpoofing: () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = coordinateText(latitude, longitude),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                    )
                    if (spoofing) {
                        Text(
                            text = stringResource(
                                R.string.spoofing_active,
                                coordinateText(spoofedLatitude, spoofedLongitude),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(imageVector = Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.cd_copy))
                }
            }
            if (warning != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onWarningClick),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = stringResource(warning.titleRes),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onNullIsland) { Text(text = stringResource(R.string.action_null_island)) }
                IconButton(onClick = onManualInput) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.cd_enter_coordinates),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(onClick = onToggleSpoofing) {
                    Icon(
                        imageVector = if (spoofing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(if (spoofing) R.string.action_stop else R.string.action_start))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoritesSheet(
    favorites: List<FavoritePoint>,
    onDismiss: () -> Unit,
    onPick: (FavoritePoint) -> Unit,
    onDelete: (FavoritePoint) -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }

    fun save() {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        onSave(trimmed)
        name = ""
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = stringResource(R.string.favorites_title), style = MaterialTheme.typography.titleLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.weight(1f),
                    label = { Text(text = stringResource(R.string.favorites_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                Button(onClick = { save() }, enabled = name.isNotBlank()) {
                    Text(text = stringResource(R.string.action_save))
                }
            }
            HorizontalDivider()
            if (favorites.isEmpty()) {
                Text(
                    text = stringResource(R.string.favorites_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                favorites.forEach { point ->
                    FavoriteRow(point = point, onPick = { onPick(point) }, onDelete = { onDelete(point) })
                }
            }
        }
    }
}

@Composable
private fun FavoriteRow(point: FavoritePoint, onPick: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = point.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = coordinateText(point.latitude, point.longitude),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(imageVector = Icons.Filled.Delete, contentDescription = stringResource(R.string.cd_delete_point))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    settings: MockSettings,
    onDismiss: () -> Unit,
    onIntervalChange: (Int) -> Unit,
    onAccuracyChange: (Float) -> Unit,
    onAltitudeChange: (Double) -> Unit,
    onJitterChange: (Boolean) -> Unit,
    onChannelChange: (SpoofChannel, Boolean) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 6.dp),
            )

            SettingSlider(
                value = settings.intervalMs.toFloat(),
                valueRange = MIN_INTERVAL_MS.toFloat()..MAX_INTERVAL_MS.toFloat(),
                steps = INTERVAL_SLIDER_STEPS,
                onCommit = { onIntervalChange(it.roundToInt()) },
                label = { stringResource(R.string.settings_interval, it.roundToInt()) },
            )
            SettingSlider(
                value = settings.accuracyMeters,
                valueRange = MIN_ACCURACY_METERS..MAX_ACCURACY_METERS,
                steps = ACCURACY_SLIDER_STEPS,
                onCommit = onAccuracyChange,
                label = { stringResource(R.string.settings_accuracy, it.roundToInt().toFloat()) },
            )
            AltitudeSetting(value = settings.altitudeMeters, onCommit = onAltitudeChange)

            SettingSwitch(title = stringResource(R.string.settings_jitter), checked = settings.jitterEnabled, onChange = onJitterChange)
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingSwitch(
                title = stringResource(R.string.settings_channel_gps),
                checked = settings.spoofGps,
                onChange = { onChannelChange(SpoofChannel.GPS, it) },
            )
            SettingSwitch(
                title = stringResource(R.string.settings_channel_network),
                checked = settings.spoofNetwork,
                onChange = { onChannelChange(SpoofChannel.NETWORK, it) },
            )
            SettingSwitch(
                title = stringResource(R.string.settings_channel_fused),
                checked = settings.spoofFused,
                onChange = { onChannelChange(SpoofChannel.FUSED, it) },
            )
        }
    }
}

/** Slider that follows the finger locally and persists the value only when the drag ends. */
@Composable
private fun SettingSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onCommit: (Float) -> Unit,
    label: @Composable (Float) -> String,
) {
    var localValue by remember { mutableFloatStateOf(value) }
    LaunchedEffect(value) { localValue = value }

    Text(
        text = label(localValue),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Slider(
        value = localValue,
        onValueChange = { localValue = it },
        modifier = Modifier.fillMaxWidth(),
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = { onCommit(localValue) },
    )
}

@Composable
private fun AltitudeSetting(value: Double, onCommit: (Double) -> Unit) {
    val altitudeRange = MIN_ALTITUDE_METERS.toDouble()..MAX_ALTITUDE_METERS.toDouble()
    var localValue by remember { mutableFloatStateOf(value.toFloat()) }
    var text by remember { mutableStateOf(formatAltitude(value)) }
    LaunchedEffect(value) {
        localValue = value.toFloat()
        text = formatAltitude(value)
    }

    val parsed = parseDecimal(text)
    val textValid = parsed != null && parsed in altitudeRange

    Text(
        text = stringResource(R.string.settings_altitude, localValue.roundToInt()),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Slider(
        value = localValue,
        onValueChange = {
            localValue = it
            text = formatAltitude(it.toDouble())
        },
        modifier = Modifier.fillMaxWidth(),
        valueRange = MIN_ALTITUDE_METERS.toFloat()..MAX_ALTITUDE_METERS.toFloat(),
        onValueChangeFinished = { onCommit(localValue.roundToInt().toDouble()) },
    )
    OutlinedTextField(
        value = text,
        onValueChange = { input -> text = sanitizeDecimalInput(input) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(text = stringResource(R.string.settings_altitude_value)) },
        supportingText = {
            if (text.isNotBlank() && !textValid) {
                Text(text = stringResource(R.string.manual_invalid))
            }
        },
        isError = text.isNotBlank() && !textValid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                if (textValid) {
                    onCommit(parsed ?: value)
                } else {
                    localValue = value.toFloat()
                    text = formatAltitude(value)
                }
            },
        ),
    )
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ManualCoordinatesDialog(onDismiss: () -> Unit, onConfirm: (Double, Double) -> Unit) {
    var latitudeText by remember { mutableStateOf("") }
    var longitudeText by remember { mutableStateOf("") }
    val latitude = parseDecimal(latitudeText)
    val longitude = parseDecimal(longitudeText)
    val latitudeValid = latitude != null && latitude in -90.0..90.0
    val longitudeValid = longitude != null && longitude in -180.0..180.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.manual_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = latitudeText,
                    onValueChange = { latitudeText = sanitizeDecimalInput(it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(text = stringResource(R.string.manual_latitude)) },
                    supportingText = {
                        if (latitudeText.isNotBlank() && !latitudeValid) {
                            Text(text = stringResource(R.string.manual_invalid))
                        }
                    },
                    isError = latitudeText.isNotBlank() && !latitudeValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = longitudeText,
                    onValueChange = { longitudeText = sanitizeDecimalInput(it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(text = stringResource(R.string.manual_longitude)) },
                    supportingText = {
                        if (longitudeText.isNotBlank() && !longitudeValid) {
                            Text(text = stringResource(R.string.manual_invalid))
                        }
                    },
                    isError = longitudeText.isNotBlank() && !longitudeValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (latitudeValid && longitudeValid) {
                                onConfirm(latitude ?: 0.0, longitude ?: 0.0)
                            }
                        },
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = latitudeValid && longitudeValid,
                onClick = { onConfirm(latitude ?: 0.0, longitude ?: 0.0) },
            ) {
                Text(text = stringResource(R.string.action_go))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun MockLocationDialog(onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.mock_dialog_title)) },
        text = { Text(text = stringResource(R.string.mock_dialog_text)) },
        confirmButton = {
            Button(onClick = onOpenSettings) {
                Text(text = stringResource(R.string.mock_dialog_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.mock_dialog_later))
            }
        },
    )
}

private fun MockSettings.withChannel(channel: SpoofChannel, enabled: Boolean): MockSettings = when (channel) {
    SpoofChannel.GPS -> copy(spoofGps = enabled)
    SpoofChannel.NETWORK -> copy(spoofNetwork = enabled)
    SpoofChannel.FUSED -> copy(spoofFused = enabled)
}

private fun hasLocationPermissions(context: Context): Boolean =
    REQUIRED_LOCATION_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

private fun requiredPermissions(): Array<String> {
    val permissions = REQUIRED_LOCATION_PERMISSIONS.toMutableList()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        permissions += Manifest.permission.POST_NOTIFICATIONS
    }
    return permissions.toTypedArray()
}

private fun isMockLocationEnabled(context: Context): Boolean = runCatching {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    appOps.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_MOCK_LOCATION,
        Process.myUid(),
        context.packageName,
    ) == AppOpsManager.MODE_ALLOWED
}.getOrDefault(false)

private fun openDeveloperSettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))
}

private fun coordinateText(latitude: Double, longitude: Double): String =
    COORDINATE_FORMAT.format(Locale.US, latitude, longitude)

/** Accepts both "." and "," as the decimal separator. */
private fun parseDecimal(raw: String): Double? = raw.trim().replace(',', '.').toDoubleOrNull()

private fun sanitizeDecimalInput(raw: String): String =
    raw.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }

private fun formatAltitude(value: Double): String = value.roundToInt().toString()
