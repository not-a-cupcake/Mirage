@file:Suppress("MagicNumber", "TooManyFunctions", "InjectDispatcher", "LongParameterList")

package io.github.mirage.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import io.github.mirage.MainActivity
import io.github.mirage.R
import io.github.mirage.data.MockSettings
import io.github.mirage.data.MockSettingsRepository
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that feeds the chosen coordinates into the system through up to three
 * channels: the GPS test provider, the network test provider and the Google Play services
 * fused provider. Every external call is wrapped in [runCatching] so the app keeps working on
 * ROMs without Google Play services and degrades gracefully when mock locations are revoked.
 */
class MockLocationService : Service() {

    data class MockState(
        val isActive: Boolean = false,
        val latitude: Double = 0.0,
        val longitude: Double = 0.0,
        val altitude: Double = 0.0,
        val selectedChannels: Int = 0,
        val activeChannels: Int = 0,
    )

    // Blocking GMS calls (Tasks.await) run here, so the scope lives on the IO dispatcher.
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsRepository by lazy { MockSettingsRepository(applicationContext) }
    private val locationManager by lazy { getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    private val fusedClient by lazy { LocationServices.getFusedLocationProviderClient(applicationContext) }

    @Volatile
    private var targetLatitude = 0.0

    @Volatile
    private var targetLongitude = 0.0

    @Volatile
    private var running = false

    @Volatile
    private var settings = MockSettings()

    @Volatile
    private var fusedMockMode = false

    // False until the first settings emission has been applied; avoids a false "no channel" warning.
    @Volatile
    private var channelsSynced = false

    private val testProviders = mutableListOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (intent == null || action == null) return START_NOT_STICKY
        when (action) {
            ACTION_STOP -> {
                stopSpoofing()
                // Only stop if nothing restarted the service after this request.
                stopSelf(startId)
            }
            ACTION_START, ACTION_UPDATE_TARGET -> {
                targetLatitude = intent.getDoubleExtra(EXTRA_LATITUDE, targetLatitude)
                targetLongitude = intent.getDoubleExtra(EXTRA_LONGITUDE, targetLongitude)
                if (running) {
                    publishState()
                } else {
                    startSpoofing()
                }
            }
            else -> return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        releaseChannels()
        serviceScope.cancel()
        _state.value = MockState()
        super.onDestroy()
    }

    private fun startSpoofing() {
        running = true
        channelsSynced = false
        if (!startAsForeground()) {
            running = false
            stopSelf()
            return
        }
        publishState()
        serviceScope.launch {
            settingsRepository.settings.collect { updated ->
                settings = updated
                applyChannels(updated)
                channelsSynced = true
            }
        }
        serviceScope.launch {
            while (isActive && running) {
                pushOnce()
                delay(settings.intervalMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS).toLong())
            }
        }
    }

    private fun stopSpoofing() {
        running = false
        releaseChannels()
        _state.value = MockState()
    }

    private fun publishState() {
        _state.value = MockState(
            isActive = running,
            latitude = targetLatitude,
            longitude = targetLongitude,
            altitude = settings.altitudeMeters,
            selectedChannels = selectedChannelCount(settings),
            activeChannels = reportedActiveChannels(settings),
        )
    }

    private fun pushOnce() {
        val current = settings
        val (latitude, longitude) = applyJitter(targetLatitude, targetLongitude, current.jitterEnabled)
        val timestamp = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()

        synchronized(testProviders) {
            testProviders.forEach { provider ->
                runCatching {
                    locationManager.setTestProviderLocation(
                        provider,
                        buildLocation(provider, latitude, longitude, current, timestamp, elapsedNanos),
                    )
                }
            }
        }
        if (current.spoofFused && fusedMockMode) {
            runCatching {
                Tasks.await(
                    fusedClient.setMockLocation(
                        buildLocation(
                            LocationManager.FUSED_PROVIDER,
                            latitude,
                            longitude,
                            current,
                            timestamp,
                            elapsedNanos,
                        ),
                    ),
                    FUSED_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
        _state.value = MockState(
            isActive = true,
            latitude = latitude,
            longitude = longitude,
            altitude = current.altitudeMeters,
            selectedChannels = selectedChannelCount(current),
            activeChannels = reportedActiveChannels(current),
        )
    }

    @SuppressLint("MissingPermission")
    private fun applyChannels(current: MockSettings) {
        val wanted = buildList<String> {
            if (current.spoofGps) add(LocationManager.GPS_PROVIDER)
            if (current.spoofNetwork) add(LocationManager.NETWORK_PROVIDER)
        }
        synchronized(testProviders) {
            testProviders.filterNot { it in wanted }.forEach { provider -> removeTestProvider(provider) }
            wanted.filterNot { it in testProviders }.forEach { provider -> addTestProvider(provider) }
        }
        if (current.spoofFused) {
            enableFusedMockMode()
        } else {
            disableFusedMockMode(await = true)
        }
    }

    private fun releaseChannels() {
        synchronized(testProviders) {
            testProviders.forEach { provider ->
                runCatching { locationManager.setTestProviderEnabled(provider, false) }
                runCatching { locationManager.removeTestProvider(provider) }
            }
            testProviders.clear()
        }
        disableFusedMockMode(await = false)
    }

    private fun addTestProvider(provider: String) {
        // Clear a stale test provider left over by an earlier service instance, if any.
        runCatching { locationManager.removeTestProvider(provider) }
        val added = runCatching {
            locationManager.addTestProvider(provider, buildProviderProperties())
        }.isSuccess
        if (!added) return
        testProviders += provider
        runCatching { locationManager.setTestProviderEnabled(provider, true) }
    }

    private fun removeTestProvider(provider: String) {
        runCatching { locationManager.setTestProviderEnabled(provider, false) }
        runCatching { locationManager.removeTestProvider(provider) }
        testProviders.remove(provider)
    }

    private fun selectedChannelCount(current: MockSettings): Int =
        listOf(current.spoofGps, current.spoofNetwork, current.spoofFused).count { it }

    private fun activeChannelCount(): Int {
        val providerCount = synchronized(testProviders) { testProviders.size }
        return providerCount + if (fusedMockMode) 1 else 0
    }

    /** Until the channels are synced, assumes the selected ones work so the UI does not flash a warning. */
    private fun reportedActiveChannels(current: MockSettings): Int =
        if (channelsSynced) activeChannelCount() else selectedChannelCount(current)

    @SuppressLint("MissingPermission")
    private fun enableFusedMockMode() {
        if (fusedMockMode) return
        val enabled = runCatching {
            Tasks.await(fusedClient.setMockMode(true), FUSED_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.isSuccess
        fusedMockMode = enabled
    }

    @SuppressLint("MissingPermission")
    private fun disableFusedMockMode(await: Boolean) {
        if (!fusedMockMode) return
        fusedMockMode = false
        runCatching {
            val task = fusedClient.setMockMode(false)
            if (await) Tasks.await(task, FUSED_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun buildProviderProperties(): ProviderProperties =
        ProviderProperties.Builder()
            .setHasAltitudeSupport(true)
            .setHasSpeedSupport(true)
            .setHasBearingSupport(true)
            .setAccuracy(ProviderProperties.ACCURACY_FINE)
            .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
            .build()

    private fun applyJitter(latitude: Double, longitude: Double, jitterEnabled: Boolean): Pair<Double, Double> {
        if (!jitterEnabled) return latitude to longitude
        val distanceMeters = Random.nextDouble(MIN_JITTER_METERS, MAX_JITTER_METERS)
        val bearingRadians = Math.toRadians(Random.nextDouble(0.0, 360.0))
        val latitudeOffset = distanceMeters * cos(bearingRadians) / METERS_PER_DEGREE
        val longitudeOffset = distanceMeters * sin(bearingRadians) /
            (METERS_PER_DEGREE * cos(Math.toRadians(latitude)))
        return (latitude + latitudeOffset) to (longitude + longitudeOffset)
    }

    private fun buildLocation(
        provider: String,
        latitude: Double,
        longitude: Double,
        current: MockSettings,
        timestamp: Long,
        elapsedNanos: Long,
    ): Location = Location(provider).apply {
        this.latitude = latitude
        this.longitude = longitude
        altitude = current.altitudeMeters
        accuracy = current.accuracyMeters.coerceAtLeast(MIN_ACCURACY_METERS)
        bearing = 0f
        speed = 0f
        time = timestamp
        elapsedRealtimeNanos = elapsedNanos
    }

    private fun startAsForeground(): Boolean = runCatching {
        ensureNotificationChannel()
        // minSdk 31: the three-arg startForeground overload is available without ServiceCompat.
        startForeground(
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
    }.isSuccess

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.mock_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, MockLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.mock_notification_title))
            .setContentText(getString(R.string.mock_notification_text))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.mock_notification_action_stop), stopPendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "mirage_mock_location"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_STOP = 1
        private const val REQUEST_OPEN_APP = 2
        private const val FUSED_TIMEOUT_MS = 3_000L
        private const val MIN_INTERVAL_MS = 200
        private const val MAX_INTERVAL_MS = 5_000
        private const val MIN_ACCURACY_METERS = 1.0f
        private const val MIN_JITTER_METERS = 1.0
        private const val MAX_JITTER_METERS = 3.0
        private const val METERS_PER_DEGREE = 111_320.0
        const val ACTION_START = "io.github.mirage.action.START"
        const val ACTION_STOP = "io.github.mirage.action.STOP"
        const val ACTION_UPDATE_TARGET = "io.github.mirage.action.UPDATE_TARGET"
        private const val EXTRA_LATITUDE = "io.github.mirage.extra.LATITUDE"
        private const val EXTRA_LONGITUDE = "io.github.mirage.extra.LONGITUDE"

        private val _state = MutableStateFlow(MockState())

        /** Spoofing status shared with the UI; survives across service instances. */
        val state: StateFlow<MockState> = _state.asStateFlow()

        /** Starts spoofing, or moves the target when spoofing is already running. */
        fun start(context: Context, latitude: Double, longitude: Double): Result<Unit> {
            val alreadyActive = _state.value.isActive
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = if (alreadyActive) ACTION_UPDATE_TARGET else ACTION_START
                putExtra(EXTRA_LATITUDE, latitude)
                putExtra(EXTRA_LONGITUDE, longitude)
            }
            return runCatching {
                if (alreadyActive) {
                    context.startService(intent)
                } else {
                    ContextCompat.startForegroundService(context, intent)
                }
            }.map { }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, MockLocationService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
