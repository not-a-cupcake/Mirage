@file:Suppress("MagicNumber", "TooManyFunctions", "InjectDispatcher", "LongParameterList")

package io.github.mirage.service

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
import androidx.core.content.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import io.github.mirage.MainActivity
import io.github.mirage.R
import io.github.mirage.data.MockSettings
import io.github.mirage.data.MockSettingsRepository
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.toRadians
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

class MockLocationService : Service() {

    data class MockState(
        val isActive: Boolean = false,
        val latitude: Double = 0.0,
        val longitude: Double = 0.0,
        val altitude: Double = 0.0,
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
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

    private var fusedMockMode = false
    private val activeTestProviders = mutableListOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSpoofing()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                targetLatitude = intent.getDoubleExtra(EXTRA_LATITUDE, 0.0)
                targetLongitude = intent.getDoubleExtra(EXTRA_LONGITUDE, 0.0)
                if (!running) startSpoofing()
            }
            ACTION_UPDATE_TARGET -> {
                targetLatitude = intent.getDoubleExtra(EXTRA_LATITUDE, targetLatitude)
                targetLongitude = intent.getDoubleExtra(EXTRA_LONGITUDE, targetLongitude)
            }
            else -> return START_NOT_STICKY
        }
        publishState()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        serviceScope.cancel()
        clearTestProviders()
        disableFusedMockMode()
        _state.value = MockState()
        super.onDestroy()
    }

    private fun startSpoofing() {
        running = true
        startAsForeground()
        serviceScope.launch {
            settingsRepository.settings.collect { updated ->
                settings = updated
                syncTestProviders(updated)
                syncFusedMockMode(updated.spoofFused)
            }
        }
        serviceScope.launch {
            while (isActive && running) {
                val current = settings
                val point = applyJitter(targetLatitude, targetLongitude, current.jitterEnabled)
                pushLocation(point.first, point.second, current)
                _state.value = MockState(
                    isActive = true,
                    latitude = point.first,
                    longitude = point.second,
                    altitude = current.altitudeMeters,
                )
                delay(current.intervalMs.coerceAtLeast(MIN_INTERVAL_MS).toLong())
            }
        }
    }

    private fun stopSpoofing() {
        running = false
        _state.value = MockState()
    }

    private fun publishState() {
        _state.value = MockState(
            isActive = running,
            latitude = targetLatitude,
            longitude = targetLongitude,
            altitude = settings.altitudeMeters,
        )
    }

    private fun syncTestProviders(current: MockSettings) {
        val wanted = mutableListOf<String>()
        if (current.spoofGps) wanted += LocationManager.GPS_PROVIDER
        if (current.spoofNetwork) wanted += LocationManager.NETWORK_PROVIDER
        synchronized(activeTestProviders) {
            activeTestProviders.filterNot { it in wanted }.forEach { provider ->
                runCatching {
                    locationManager.setTestProviderEnabled(provider, false)
                    locationManager.removeTestProvider(provider)
                }
                activeTestProviders.remove(provider)
            }
            wanted.filterNot { it in activeTestProviders }.forEach { provider ->
                runCatching {
                    locationManager.addTestProvider(provider, buildProviderProperties())
                    locationManager.setTestProviderEnabled(provider, true)
                    activeTestProviders += provider
                }
            }
        }
    }

    private fun syncFusedMockMode(enabled: Boolean) {
        if (enabled == fusedMockMode) return
        runCatching {
            Tasks.await(fusedClient.setMockMode(enabled), FUSED_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            fusedMockMode = enabled
        }
    }

    private fun disableFusedMockMode() {
        if (!fusedMockMode) return
        runCatching { fusedClient.setMockMode(false) }
        fusedMockMode = false
    }

    private fun clearTestProviders() {
        synchronized(activeTestProviders) {
            activeTestProviders.forEach { provider ->
                runCatching {
                    locationManager.setTestProviderEnabled(provider, false)
                    locationManager.removeTestProvider(provider)
                }
            }
            activeTestProviders.clear()
        }
    }

    private fun buildProviderProperties(): ProviderProperties =
        ProviderProperties.Builder()
            .setHasAltitudeSupport(true)
            .setHasSpeedSupport(true)
            .setHasBearingSupport(true)
            .setAccuracy(ProviderProperties.ACCURACY_FINE)
            .setPowerUsage(ProviderProperties.POWER_LOW)
            .build()

    private fun applyJitter(latitude: Double, longitude: Double, jitterEnabled: Boolean): Pair<Double, Double> {
        if (!jitterEnabled) return latitude to longitude
        val distanceMeters = Random.nextDouble(1.0, 3.0)
        val bearingRadians = toRadians(Random.nextDouble(0.0, 360.0))
        val latitudeOffset = distanceMeters * cos(bearingRadians) / METERS_PER_DEGREE
        val longitudeOffset = distanceMeters * sin(bearingRadians) / (METERS_PER_DEGREE * cos(toRadians(latitude)))
        return (latitude + latitudeOffset) to (longitude + longitudeOffset)
    }

    private fun pushLocation(latitude: Double, longitude: Double, current: MockSettings) {
        val timestamp = System.currentTimeMillis()
        val elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        synchronized(activeTestProviders) {
            activeTestProviders.forEach { provider ->
                runCatching {
                    locationManager.setTestProviderLocation(
                        provider,
                        buildLocation(provider, latitude, longitude, current, timestamp, elapsedRealtimeNanos),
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
                            elapsedRealtimeNanos,
                        ),
                    ),
                    FUSED_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
    }

    private fun buildLocation(
        provider: String,
        latitude: Double,
        longitude: Double,
        current: MockSettings,
        timestamp: Long,
        elapsedRealtimeNanos: Long,
    ): Location = Location(provider).apply {
        this.latitude = latitude
        this.longitude = longitude
        altitude = current.altitudeMeters
        accuracy = current.accuracyMeters.coerceAtLeast(MIN_ACCURACY_METERS)
        bearing = 0f
        speed = 0f
        time = timestamp
        elapsedRealtimeNanos = elapsedRealtimeNanos
    }

    private fun startAsForeground() {
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        }.onFailure { stopSelf() }
    }

    private fun buildNotification(): Notification {
        ensureNotificationChannel()
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, MockLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.mock_notification_title))
            .setContentText(getString(R.string.mock_notification_text))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.mock_notification_action_stop), stopPendingIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.mock_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "mirage_mock_location"
        private const val NOTIFICATION_ID = 1001
        private const val FUSED_TIMEOUT_MS = 3_000L
        private const val MIN_INTERVAL_MS = 100
        private const val MIN_ACCURACY_METERS = 1.0f
        private const val METERS_PER_DEGREE = 111_320.0
        const val ACTION_START = "io.github.mirage.action.START"
        const val ACTION_STOP = "io.github.mirage.action.STOP"
        const val ACTION_UPDATE_TARGET = "io.github.mirage.action.UPDATE_TARGET"
        private const val EXTRA_LATITUDE = "io.github.mirage.extra.LATITUDE"
        private const val EXTRA_LONGITUDE = "io.github.mirage.extra.LONGITUDE"

        private val _state = MutableStateFlow(MockState())
        val state: StateFlow<MockState> = _state.asStateFlow()

        fun start(context: Context, latitude: Double, longitude: Double) {
            val alreadyActive = _state.value.isActive
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = if (alreadyActive) ACTION_UPDATE_TARGET else ACTION_START
                putExtra(EXTRA_LATITUDE, latitude)
                putExtra(EXTRA_LONGITUDE, longitude)
            }
            runCatching {
                if (alreadyActive) {
                    context.startService(intent)
                } else {
                    ContextCompat.startForegroundService(context, intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, MockLocationService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
