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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.osmdroid.events.MapEventsOverlay
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

enum class SpoofChannel { GPS, NETWORK, FUSED }

@Composable
fun MapScreen(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val searchState by viewModel.searchState.collectAsState()
    val query by viewModel.query.collectAsState()
    val serviceState by MockLocationService.state.collectAsState()
    val realPosition by viewModel.realPosition.collectAsState()

    val mapView = remember { MapView(context) }
    var centerLatitude by remember { mutableDoubleStateOf(0.0) }
    var centerLongitude by remember { mutableDoubleStateOf(0.0) }
    var centerZoom by remember { mutableDoubleStateOf(14.0) }

    var showFavoritesSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showMockPermissionDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }

    fun flyTo(latitude: Double, longitude: Double) {
        mapView.controller.animateTo(GeoPoint(latitude, longitude))
    }

    fun startSpoofing() {
        when {
            !hasLocationPermissions(context) -> permissionLauncher.launch(requiredPermissions())
            !isMockLocationEnabled(context) -> showMockPermissionDialog = true
            else -> runCatching { viewModel.startSpoofing(centerLatitude, centerLongitude) }
                .onFailure { failure -> if (failure is SecurityException) showMockPermissionDialog = true }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            mapView.apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                isTilesScaledToDpi = true
                minZoomLevel = 3.0
                maxZoomLevel = 20.0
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
                            centerLatitude = mapCenter.latitude
                            centerLongitude = mapCenter.longitude
                            centerZoom = zoomLevelDouble
                            return false
                        }

                        override fun onZoom(event: ZoomEvent?): Boolean {
                            centerZoom = zoomLevelDouble
                            return false
                        }
                    },
                )
            }
        },
        update = { },
    )

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            viewModel.saveMapPosition(centerLatitude, centerLongitude, centerZoom)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(Unit) {
        val saved = viewModel.lastMapPosition.filterNotNull().first()
        mapView.controller.setCenter(GeoPoint(saved.latitude, saved.longitude))
        mapView.controller.setZoom(saved.zoom)
    }

    LaunchedEffect(realPosition) {
        realPosition?.let { position ->
            mapView.controller.animateTo(GeoPoint(position.latitude, position.longitude))
            viewModel.consumeRealPosition()
        }
    }

    LaunchedEffect(serviceState.isActive, centerLatitude, centerLongitude) {
        if (serviceState.isActive) viewModel.updateSpoofTarget(centerLatitude, centerLongitude)
    }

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
        MapFab(Icons.Filled.Add, "Zoom in") { mapView.controller.zoomIn() }
        MapFab(Icons.Filled.Remove, "Zoom out") { mapView.controller.zoomOut() }
        MapFab(Icons.Filled.MyLocation, "My real location") {
            if (hasLocationPermissions(context)) {
                viewModel.locateMe()
            } else {
                permissionLauncher.launch(requiredPermissions())
            }
        }
        MapFab(Icons.Filled.Star, "Favorites") { showFavoritesSheet = true }
        MapFab(Icons.Filled.Settings, "Spoofing settings") { showSettingsSheet = true }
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
        modifier = Modifier.align(Alignment.BottomCenter),
        spoofing = serviceState.isActive,
        spoofedLatitude = serviceState.latitude,
        spoofedLongitude = serviceState.longitude,
        latitude = centerLatitude,
        longitude = centerLongitude,
        onCopy = { copyToClipboard(context, coordinateText(centerLatitude, centerLongitude)) },
        onNullIsland = { flyTo(0.0, 0.0) },
        onManualInput = { showManualDialog = true },
        onToggleSpoofing = {
            if (serviceState.isActive) {
                viewModel.stopSpoofing()
            } else {
                startSpoofing()
            }
        },
    )

    if (showFavoritesSheet) {
        FavoritesSheet(
            favorites = favorites,
            onDismiss = { showFavoritesSheet = false },
            onPick = { point ->
                flyTo(point.latitude, point.longitude)
                showFavoritesSheet = false
            },
            onDelete = viewModel::removeFavorite,
            onSave = { name -> viewModel.addFavorite(name, centerLatitude, centerLongitude) },
        )
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settings = settings,
            onDismiss = { showSettingsSheet = false },
            onIntervalChange = { value -> viewModel.updateSettings { it.copy(intervalMs = value.roundToInt()) } },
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
private fun MapFab(icon: ImageVector, description: String, onClick: () -> Unit) {
    SmallFloatingActionButton(onClick = onClick) {
        Icon(imageVector = icon, contentDescription = description)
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
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
        ) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(text = "Search place or lat, lon") },
                leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        searchState.loading -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                        query.isNotEmpty() -> IconButton(onClick = { onQueryChange("") }) {
                            Icon(imageVector = Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
        }

        val showResults = query.isNotBlank() &&
            (searchState.loading || searchState.results.isNotEmpty() || searchState.failed)
        if (showResults) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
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
                        Text(text = "Searching…", style = MaterialTheme.typography.bodyMedium)
                    }
                    searchState.results.isEmpty() -> Text(
                        text = if (searchState.failed) "Search failed. Check your connection." else "Nothing found",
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = result.subtitle,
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
    spoofedLatitude: Double,
    spoofedLongitude: Double,
    latitude: Double,
    longitude: Double,
    onCopy: () -> Unit,
    onNullIsland: () -> Unit,
    onManualInput: () -> Unit,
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
                            text = "Spoofing " + coordinateText(spoofedLatitude, spoofedLongitude),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(imageVector = Icons.Filled.ContentCopy, contentDescription = "Copy coordinates")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onNullIsland) { Text(text = "0.0, 0.0") }
                IconButton(onClick = onManualInput) {
                    Icon(imageVector = Icons.Filled.Edit, contentDescription = "Enter coordinates")
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(onClick = onToggleSpoofing) {
                    Icon(
                        imageVector = if (spoofing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = if (spoofing) "Stop spoofing" else "Start spoofing")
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "Favorites", style = MaterialTheme.typography.titleLarge)
            if (favorites.isEmpty()) {
                Text(
                    text = "No saved points yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(favorites, key = { it.id }) { point ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(point) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = point.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = coordinateText(point.latitude, point.longitude),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDelete(point) }) {
                                Icon(imageVector = Icons.Filled.Delete, contentDescription = "Delete point")
                            }
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.weight(1f),
                    label = { Text(text = "Save current point as") },
                    singleLine = true,
                )
                Button(onClick = {
                    onSave(name)
                    name = ""
                }) {
                    Text(text = "Save")
                }
            }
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
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Spoofing settings",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 6.dp),
            )

            SliderLabel(text = "Interval: %d ms".format(Locale.US, settings.intervalMs))
            Slider(
                value = settings.intervalMs.toFloat(),
                onValueChange = { onIntervalChange(it.roundToInt()) },
                valueRange = 200f..5000f,
            )

            SliderLabel(text = "Accuracy: %.0f m".format(Locale.US, settings.accuracyMeters))
            Slider(
                value = settings.accuracyMeters,
                onValueChange = onAccuracyChange,
                valueRange = 1f..50f,
            )

            SliderLabel(text = "Altitude: %.0f m".format(Locale.US, settings.altitudeMeters))
            Slider(
                value = settings.altitudeMeters.toFloat(),
                onValueChange = { onAltitudeChange(it.roundToInt().toDouble()) },
                valueRange = -1000f..9000f,
            )

            SettingSwitch(
                title = "Random jitter (±1–3 m drift)",
                checked = settings.jitterEnabled,
                onChange = onJitterChange,
            )
            SettingSwitch(
                title = "GPS provider channel",
                checked = settings.spoofGps,
                onChange = { onChannelChange(SpoofChannel.GPS, it) },
            )
            SettingSwitch(
                title = "Network provider channel",
                checked = settings.spoofNetwork,
                onChange = { onChannelChange(SpoofChannel.NETWORK, it) },
            )
            SettingSwitch(
                title = "Fused location channel (Google Play services)",
                checked = settings.spoofFused,
                onChange = { onChannelChange(SpoofChannel.FUSED, it) },
            )
        }
    }
}

@Composable
private fun SliderLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val latitude = latitudeText.toDoubleOrNull()
    val longitude = longitudeText.toDoubleOrNull()
    val latitudeValid = latitude != null && latitude >= -90.0 && latitude <= 90.0
    val longitudeValid = longitude != null && longitude >= -180.0 && longitude <= 180.0
    val canConfirm = latitudeValid && longitudeValid
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Enter coordinates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = latitudeText,
                    onValueChange = { latitudeText = it },
                    label = { Text(text = "Latitude (-90…90)") },
                    isError = latitudeText.isNotBlank() && !latitudeValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = longitudeText,
                    onValueChange = { longitudeText = it },
                    label = { Text(text = "Longitude (-180…180)") },
                    isError = longitudeText.isNotBlank() && !longitudeValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canConfirm,
                onClick = { onConfirm(latitude ?: 0.0, longitude ?: 0.0) },
            ) {
                Text(text = "Go")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(text = "Cancel") } },
    )
}

@Composable
private fun MockLocationDialog(onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Mock locations are disabled") },
        text = {
            Text(
                text = "Select Mirage as the mock location app first: " +
                    "Settings → Developer options → Select mock location app.",
            )
        },
        confirmButton = { Button(onClick = onOpenSettings) { Text(text = "Open developer settings") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(text = "Later") } },
    )
}

private fun MockSettings.withChannel(channel: SpoofChannel, enabled: Boolean): MockSettings = when (channel) {
    SpoofChannel.GPS -> copy(spoofGps = enabled)
    SpoofChannel.NETWORK -> copy(spoofNetwork = enabled)
    SpoofChannel.FUSED -> copy(spoofFused = enabled)
}

private fun hasLocationPermissions(context: Context): Boolean {
    val fineGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    return fineGranted && coarseGranted
}

private fun requiredPermissions(): Array<String> {
    val permissions = mutableListOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )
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
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Mirage coordinates", text))
}

private fun coordinateText(latitude: Double, longitude: Double): String =
    "%.5f, %.5f".format(Locale.US, latitude, longitude)
