package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowCircleUp
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Share
import com.bayride.app.model.RecordedDeviceMetadata
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.engine.GhostEngine
import com.bayride.app.ui.cockpit.CompletedSegmentsSummaryCard
import com.bayride.app.ui.cockpit.GhostRaceResultCard
import com.bayride.app.ui.theme.BayRideColors
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun RideDetailScreen(
    rideId: String,
    deps: BayRideUiDependencies,
    onBack: () -> Unit
) {
    val profile by deps.profile.collectAsStateWithLifecycle()
    val history by deps.historyStore.state.collectAsStateWithLifecycle()
    val health by deps.healthService.state.collectAsStateWithLifecycle()
    val strava by deps.stravaService.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val ride = remember(history.rides, rideId) {
        history.rides.firstOrNull { it.id == rideId }
    }

    var isSavingHealth by remember { mutableStateOf(false) }
    var isUploadingStrava by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
    ) {
        // Top back navigation bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = BayRideColors.Cyan
                )
            }
            Text(
                text = ride?.routeName ?: "Ride Detail",
                color = BayRideColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp)
            )
        }

        if (ride == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Ride not found.",
                    color = BayRideColors.TextSecondary,
                    fontSize = 15.sp
                )
            }
            return@Column
        }

        val stats = listOf(
            "Duration" to ride.formattedDuration,
            "Distance" to profile.formatDistance(ride.totalDistanceMeters),
            "Elevation Gain" to profile.formatElevation(ride.totalElevationGainMeters),
            "Avg Speed" to profile.formatSpeed(ride.averageSpeedMPS, includeUnit = true),
            "Avg Power" to "${ride.averagePowerWatts} W",
            "Normalized Power" to "${ride.normalizedPowerWatts} W",
            "Max Power" to "${ride.maxPowerWatts} W",
            "IF / TSS" to String.format(Locale.US, "%.2f / %.0f", ride.intensityFactor, ride.tss),
            "Avg Cadence" to String.format(Locale.US, "%.0f rpm", ride.averageCadenceRPM),
            "Avg / Max HR" to (ride.averageHeartRateBPM?.let { "$it / ${ride.maxHeartRateBPM ?: 0} bpm" } ?: "--"),
            "Calories" to String.format(Locale.US, "%.0f kcal", ride.totalCalories),
            "Source" to ride.deviceDisplayLabel
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (ride.samples.size >= 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    RideRouteMiniMap(
                        samples = ride.samples,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // 12-tile 2-col stats grid
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                stats.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { (title, value) ->
                            DetailStatCard(
                                title = title,
                                value = value,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            statusBanner?.let { banner ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = BayRideColors.Cyan.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = banner,
                        color = BayRideColors.Cyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Devices Used card (with protocol badge & battery %)
            if (ride.connectedDevices.isNotEmpty()) {
                DevicesUsedCard(devices = ride.connectedDevices)
            }

            // Ghost Race Result card
            ride.ghostSummary?.let { summary ->
                GhostRaceResultCard(summary = summary)
            }

            // Completed Segments list
            val completedSegs = ride.completedSegments.orEmpty()
            if (completedSegs.isNotEmpty()) {
                CompletedSegmentsSummaryCard(
                    segments = completedSegs,
                    onOpenLeaderboard = { segId -> deps.openStravaLeaderboard(segId) }
                )
            }

            // Sync & Export actions
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val healthEnabled = !ride.savedToHealth && !isSavingHealth && health.isAvailable
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionRowButton(
                        icon = if (ride.savedToHealth) Icons.Rounded.CheckCircle else Icons.Rounded.Favorite,
                        label = if (ride.savedToHealth) "Saved to Health Connect" else "Save to Health Connect",
                        tint = if (ride.savedToHealth) BayRideColors.Green else (if (health.isAvailable) BayRideColors.Pink else BayRideColors.TextSecondary),
                        background = BayRideColors.Pink.copy(alpha = if (health.isAvailable) 0.20f else 0.10f),
                        enabled = healthEnabled,
                        isLoading = isSavingHealth,
                        onClick = {
                            scope.launch {
                                isSavingHealth = true
                                val result = deps.healthService.saveRide(
                                    ride = ride,
                                    includeRoute = profile.attachVirtualRouteToHealth
                                )
                                result.onSuccess { sessionId ->
                                    deps.historyStore.updateRide(
                                        ride.copy(
                                            savedToHealth = true,
                                            healthSessionId = sessionId
                                        )
                                    )
                                    statusBanner = "Saved to Health Connect successfully."
                                }.onFailure { err ->
                                    statusBanner = "Health Connect error: ${err.message}"
                                }
                                isSavingHealth = false
                            }
                        }
                    )
                    if (!health.isAvailable) {
                        Text(
                            text = health.statusMessage,
                            color = BayRideColors.TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                val stravaActivityId = ride.stravaActivityId
                if (stravaActivityId != null) {
                    ActionRowButton(
                        icon = Icons.Rounded.CheckCircle,
                        label = "View on Strava (#$stravaActivityId)",
                        tint = BayRideColors.Orange,
                        background = BayRideColors.Orange.copy(alpha = 0.22f),
                        enabled = true,
                        isLoading = false,
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = {
                            deps.openExternalUrl("https://www.strava.com/activities/$stravaActivityId")
                        }
                    )
                } else {
                    ActionRowButton(
                        icon = Icons.Rounded.ArrowCircleUp,
                        label = "Upload .FIT to Strava",
                        tint = BayRideColors.Orange,
                        background = BayRideColors.Orange.copy(alpha = 0.20f),
                        enabled = !isUploadingStrava && strava.isConnected,
                        isLoading = isUploadingStrava,
                        onClick = {
                            scope.launch {
                                isUploadingStrava = true
                                try {
                                    val fitBytes = deps.historyStore.fitData(ride)
                                    val result = deps.stravaService.uploadRide(
                                        ride = ride,
                                        fitData = fitBytes,
                                        sportType = profile.stravaSportType
                                    )
                                    result.onSuccess { activityId ->
                                        deps.historyStore.updateRide(
                                            ride.copy(stravaActivityId = activityId)
                                        )
                                        statusBanner = "Uploaded to Strava (Activity #$activityId)."
                                    }.onFailure { err ->
                                        statusBanner = "Strava error: ${err.message}"
                                    }
                                } catch (t: Throwable) {
                                    statusBanner = "Strava error: ${t.message}"
                                } finally {
                                    isUploadingStrava = false
                                }
                            }
                        }
                    )
                }

                ActionRowButton(
                    icon = Icons.Rounded.Share,
                    label = "Export .FIT File",
                    tint = BayRideColors.TextPrimary,
                    background = Color.White.copy(alpha = 0.08f),
                    enabled = true,
                    isLoading = false,
                    onClick = {
                        val file = deps.historyStore.fitFile(ride)
                        if (file != null) {
                            deps.shareFitFile(file)
                        } else {
                            statusBanner = "Could not locate .FIT file for this ride."
                        }
                    }
                )

                // Share Ghost (.bayride-ghost) — local BayRide rides only
                ActionRowButton(
                    icon = Icons.Rounded.Share,
                    label = "Share Ghost (.bayride-ghost)",
                    tint = BayRideColors.Purple,
                    background = BayRideColors.Purple.copy(alpha = 0.18f),
                    enabled = ride.samples.size >= 2,
                    isLoading = false,
                    onClick = {
                        val track = GhostEngine.fromLocalRide(ride)
                        if (track != null) {
                            deps.shareGhostFile(track)
                                .onFailure { err ->
                                    statusBanner = err.message ?: "Unable to share ghost file."
                                }
                        } else {
                            statusBanner = "Not enough samples to export a ghost file."
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DevicesUsedCard(devices: List<RecordedDeviceMetadata>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "DEVICES USED",
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            devices.forEach { device ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(BayRideColors.Cyan.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = deviceCategoryIcon(device.category),
                            contentDescription = null,
                            tint = BayRideColors.Cyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = device.name,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ProtocolBadge(protocolKind = device.protocolUsed, compact = true)
                        }
                        val details = listOfNotNull(device.manufacturer, device.model)
                            .filter { it.isNotBlank() }
                        if (details.isNotEmpty()) {
                            Text(
                                text = details.joinToString(" • "),
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                    device.batteryPercent?.let { battery ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = if (battery <= 15) Icons.Rounded.BatteryAlert else Icons.Rounded.BatteryStd,
                                contentDescription = null,
                                tint = if (battery <= 15) BayRideColors.Red else BayRideColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "$battery%",
                                color = if (battery <= 15) BayRideColors.Red else BayRideColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailStatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title.uppercase(Locale.US),
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                color = BayRideColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActionRowButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    background: Color,
    enabled: Boolean,
    isLoading: Boolean,
    trailingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled || isLoading) 1f else 0.50f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = background
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                color = tint,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (isLoading) {
                CircularProgressIndicator(
                    color = tint,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
