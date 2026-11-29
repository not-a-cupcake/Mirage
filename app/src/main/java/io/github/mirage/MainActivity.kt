package io.github.mirage

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.mirage.ui.screens.MapScreen
import io.github.mirage.ui.theme.MirageTheme
import java.io.File
import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureOsmdroid()
        setContent {
            MirageTheme {
                MapScreen()
            }
        }
    }

    private fun configureOsmdroid() {
        val basePath = File(cacheDir, "osmdroid")
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = basePath
            osmdroidTileCache = File(basePath, "tiles")
        }
    }
}
