package com.bayride.app

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.engine.SegmentEngine
import com.bayride.app.integrations.FitExportHelper
import com.bayride.app.integrations.FitFileEncoder
import com.bayride.app.integrations.GhostFileCodec
import com.bayride.app.integrations.StravaService
import com.bayride.app.model.GhostFilePayload
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.TrailRoute
import com.bayride.app.ui.cockpit.RideCockpitScreen
import com.bayride.app.ui.screens.MainTabsScreen
import com.bayride.app.ui.theme.BayRideTheme
import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset
import kotlinx.coroutines.launch
import java.io.File

class BayRideAppViewModel(application: Application) : AndroidViewModel(application) {
    val appState: BayRideAppState = BayRideAppState(application)

    override fun onCleared() {
        appState.cleanup()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {

    private val viewModel: BayRideAppViewModel by viewModels()
    private val appState: BayRideAppState
        get() = viewModel.appState

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        appState.bluetooth.refreshAvailability()
    }

    private val healthPermissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) {
        appState.refreshHealthStatusAsync()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        } else {
            handleStravaCallbackIfPresent(intent)
        }

        setContent {
            BayRideTheme {
                val rideState by appState.rideController.state.collectAsStateWithLifecycle()
                val demoHideSimDrawer by appState.demoHideSimDrawer.collectAsStateWithLifecycle()
                val demoCockpitMode by appState.demoCockpitMode.collectAsStateWithLifecycle()
                val demoWorldCamera by appState.demoWorldCamera.collectAsStateWithLifecycle()
                val demoAtmosphere by appState.demoAtmosphere.collectAsStateWithLifecycle()
                val demoShowPiP by appState.demoShowPiP.collectAsStateWithLifecycle()
                val demoPacer by appState.demoPacer.collectAsStateWithLifecycle()
                val demoGhost by appState.demoGhost.collectAsStateWithLifecycle()
                val demoSegment by appState.demoSegment.collectAsStateWithLifecycle()
                val demoPreset by appState.demoPreset.collectAsStateWithLifecycle()
                val demoCameraPreset by appState.demoCameraPreset.collectAsStateWithLifecycle()

                LaunchedEffect(rideState.isActiveRidePresented) {
                    if (rideState.isActiveRidePresented) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                val deps = remember(
                    demoHideSimDrawer,
                    demoCockpitMode,
                    demoWorldCamera,
                    demoAtmosphere,
                    demoShowPiP,
                    demoPacer,
                    demoGhost,
                    demoSegment,
                    demoPreset,
                    demoCameraPreset
                ) {
                    appState.buildUiDependencies(
                        shareFitFile = { file ->
                            runCatching { FitExportHelper.shareFitFile(this@MainActivity, file) }
                                .onFailure { e ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Unable to share FIT file: ${e.message}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        },
                        requestBlePermissions = ::requestBlePermissions,
                        launchHealthPermissions = ::launchHealthPermissions,
                        launchStravaOAuth = ::launchStravaOAuth,
                        openExternalUrl = ::openExternalUrl,
                        shareGhostFile = ::shareGhostFile,
                        exportFitCourse = ::exportFitCourse,
                        openStravaLeaderboard = ::openStravaLeaderboard,
                        demoHideSimDrawer = demoHideSimDrawer,
                        demoCockpitMode = demoCockpitMode,
                        demoWorldCamera = demoWorldCamera,
                        demoAtmosphere = demoAtmosphere,
                        demoShowPiP = demoShowPiP,
                        demoPacer = demoPacer,
                        demoGhost = demoGhost,
                        demoSegment = demoSegment,
                        demoPreset = demoPreset,
                        demoCameraPreset = demoCameraPreset
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    MainTabsScreen(deps = deps)

                    AnimatedVisibility(
                        visible = rideState.isActiveRidePresented,
                        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 6 }),
                        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 6 })
                    ) {
                        RideCockpitScreen(deps = deps)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        appState.bluetooth.refreshAvailability()
        appState.refreshHealthStatusAsync()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        handleStravaCallbackIfPresent(intent)
        handleIncomingRouteFileIfPresent(intent)
        applyDemoIntentIfPresent(intent)
    }

    private fun handleIncomingRouteFileIfPresent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        if (uri.scheme == StravaService.CALLBACK_SCHEME) return
        if (uri.scheme != "content" && uri.scheme != "file") return

        val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_route.gpx"
        val lower = displayName.lowercase()
        val mime = intent.type?.lowercase().orEmpty()
        val looksLikeRoute = lower.endsWith(".gpx") || lower.endsWith(".fit") ||
            mime.contains("gpx") || mime == "application/xml" || mime == "text/xml" ||
            mime == "application/octet-stream"
        if (!looksLikeRoute) return

        runCatching {
            val stream = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open route file.")
            stream.use { appState.importRouteStream(it, displayName) }.getOrThrow()
        }.onSuccess { route ->
            appState.setSelectedTab(0)
            Toast.makeText(this, "Imported route: ${route.name}", Toast.LENGTH_SHORT).show()
            intent.data = null
        }.onFailure { err ->
            Log.w(TAG, "Failed to import incoming route file: $uri", err)
            Toast.makeText(
                this,
                err.message ?: "Unable to import route file.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun handleStravaCallbackIfPresent(intent: Intent?) {
        val data: Uri = intent?.data ?: return
        if (data.scheme == StravaService.CALLBACK_SCHEME &&
            data.host == StravaService.CALLBACK_DOMAIN &&
            data.path?.startsWith("/strava/callback") == true
        ) {
            appState.scope.launch {
                appState.stravaService.handleOAuthCallback(data)
                    .onSuccess {
                        Toast.makeText(
                            this@MainActivity,
                            "Strava connected!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            this@MainActivity,
                            err.message ?: "Strava authorization failed",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            intent.data = null
        }
    }

    @Suppress("DEPRECATION")
    private fun applyDemoIntentIfPresent(intent: Intent) {
        val extras = intent.extras ?: return
        val screen = extras.getString("demoScreen")
            ?: extras.get("demoScreen")?.toString()
        val hasDemoFlags = screen != null ||
            extras.containsKey("demoHideSimDrawer") ||
            extras.containsKey("demoCockpitMode") ||
            extras.containsKey("demoWorldCamera") ||
            extras.containsKey("demoAtmosphere") ||
            extras.containsKey("demoShowPiP") ||
            extras.containsKey("demoPacer") ||
            extras.containsKey("demoGhost") ||
            extras.containsKey("demoSegment") ||
            extras.containsKey("demoPreset") ||
            extras.containsKey("demoCameraPreset")
        if (!hasDemoFlags) return

        val routeId = extras.get("demoRoute")?.toString()
        val workoutId = extras.get("demoWorkout")?.toString()
        val progress = parseDoubleExtra(extras.get("demoProgress"))
        val power = parseIntExtra(extras.get("demoPower"))
        val hideSimDrawer = parseBooleanExtra(extras.get("demoHideSimDrawer"))

        val cockpitMode = when (extras.get("demoCockpitMode")?.toString()?.lowercase()) {
            "world", "world3d", "3d" -> CockpitViewMode.World3D
            "map", "map3d", "3dmap" -> CockpitViewMode.Map3D
            else -> null
        }
        val worldCamera = when (extras.get("demoWorldCamera")?.toString()?.lowercase()) {
            "roadpov", "road", "pov", "fpv" -> WorldCameraPreset.RoadPOV
            "riderchase", "chase", "rider" -> WorldCameraPreset.RiderChase
            "drone", "scenicdrone", "scenic" -> WorldCameraPreset.ScenicDrone
            else -> null
        }
        val atmosphere = when (extras.get("demoAtmosphere")?.toString()?.lowercase()) {
            "goldencoast", "golden" -> WorldAtmosphere.goldenCoast
            "crispmorning", "morning" -> WorldAtmosphere.crispMorning
            "redwoodmist", "mist" -> WorldAtmosphere.redwoodMist
            "sunsetridge", "sunset" -> WorldAtmosphere.sunsetRidge
            else -> null
        }
        val showPiP = if (extras.containsKey("demoShowPiP")) {
            parseBooleanExtra(extras.get("demoShowPiP"))
        } else {
            null
        }
        val showPacer = if (extras.containsKey("demoPacer")) {
            parseBooleanExtra(extras.get("demoPacer"))
        } else {
            null
        }
        val demoGhost = extras.get("demoGhost")?.toString()?.takeIf { it.isNotBlank() }
        val demoSegment = extras.get("demoSegment")?.toString()?.takeIf { it.isNotBlank() }
        val demoPreset = extras.get("demoPreset")?.toString()?.takeIf { it.isNotBlank() }
        val demoCameraPreset = extras.get("demoCameraPreset")?.toString()?.takeIf { it.isNotBlank() }

        appState.applyDemoLaunchOptions(
            screen = screen,
            routeId = routeId,
            workoutId = workoutId,
            progress = progress,
            powerWatts = power,
            hideSimDrawer = hideSimDrawer,
            cockpitMode = cockpitMode,
            worldCamera = worldCamera,
            atmosphere = atmosphere,
            showPiP = showPiP,
            showPacer = showPacer,
            demoGhost = demoGhost,
            demoSegment = demoSegment,
            demoPreset = demoPreset,
            demoCameraPreset = demoCameraPreset
        )
    }

    private fun parseDoubleExtra(raw: Any?): Double? = when (raw) {
        is Double -> raw
        is Float -> raw.toDouble()
        is Int -> raw.toDouble()
        is Long -> raw.toDouble()
        is String -> raw.toDoubleOrNull()
        else -> null
    }

    private fun parseIntExtra(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Long -> raw.toInt()
        is Double -> raw.toInt()
        is Float -> raw.toInt()
        is String -> raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt()
        else -> null
    }

    private fun parseBooleanExtra(raw: Any?): Boolean = when (raw) {
        is Boolean -> raw
        is String -> raw.equals("true", ignoreCase = true) || raw == "1"
        is Int -> raw != 0
        else -> false
    }

    private fun requestBlePermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        blePermissionLauncher.launch(permissions)
    }

    private fun launchHealthPermissions() {
        val state = appState.healthService.state.value
        if (state.needsInstall) {
            openExternalUrl("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata")
            return
        }
        if (!state.isAvailable) {
            Toast.makeText(
                this,
                "Health Connect is not available on this device.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        runCatching {
            healthPermissionLauncher.launch(appState.healthService.requiredPermissions)
        }.onFailure { err ->
            Log.w(TAG, "Unable to launch Health Connect permissions", err)
            Toast.makeText(
                this,
                "Could not open Health Connect permissions.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun launchStravaOAuth() {
        val forceUpgrade = appState.stravaService.state.value.needsScopeUpgrade
        appState.stravaService.launchOAuth(this, forceReauthorize = forceUpgrade).onFailure { err ->
            Toast.makeText(
                this,
                err.message ?: "Unable to start Strava authorization.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openStravaLeaderboard(segmentId: Long) {
        val appUri = Uri.parse(SegmentEngine.stravaLeaderboardAppUri(segmentId))
        val launchedApp = runCatching {
            val appIntent = Intent(Intent.ACTION_VIEW, appUri)
            startActivity(appIntent)
        }.isSuccess
        if (!launchedApp) {
            openExternalUrl(SegmentEngine.stravaLeaderboardWebUrl(segmentId))
        }
    }

    private fun exportFitCourse(route: TrailRoute): Result<Unit> {
        return runCatching {
            val bytes = FitFileEncoder.encodeCourse(route)
            val dir = File(filesDir, "BayRide/FIT")
            dir.mkdirs()
            val safeName = route.name
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .trim('_')
                .ifBlank { "BayRide_Course" }
            val file = File(dir, "$safeName.fit")
            file.writeBytes(bytes)
            FitExportHelper.shareFitFile(this, file)
        }.onFailure { err ->
            Toast.makeText(
                this,
                err.message ?: "Unable to export .FIT course.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun shareGhostFile(track: GhostTrack): Result<Unit> {
        return GhostFileCodec.encode(track).mapCatching { bytes ->
            // Write under BayRide/FIT/ so existing FileProvider config serves the URI without manifest changes.
            val dir = File(filesDir, "BayRide/FIT")
            dir.mkdirs()
            val safeName = track.name
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .trim('_')
                .ifBlank { "bayride_ghost" }
            val file = File(dir, "$safeName.${GhostFilePayload.FILE_EXTENSION}")
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, file.name)
                clipData = android.content.ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(sendIntent, "Share Ghost (.bayride-ghost)"))
        }.onFailure { err ->
            Toast.makeText(
                this,
                err.message ?: "Unable to share ghost file.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Failed to open external URL: $url", err)
            Toast.makeText(
                this,
                "Unable to open link.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
