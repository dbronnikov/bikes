package com.bayride.app.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.ArrowCircleUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.engine.GhostEngine
import com.bayride.app.model.CompletedSegmentEffort
import com.bayride.app.model.GhostRaceSummary
import com.bayride.app.model.RideRecord
import com.bayride.app.model.SegmentTimeParser
import com.bayride.app.ui.theme.BayRideColors
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun RideSummarySheet(
    record: RideRecord,
    deps: BayRideUiDependencies,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile by deps.profile.collectAsState()
    val healthState by deps.healthService.state.collectAsState()
    val stravaState by deps.stravaService.state.collectAsState()
    val scope = rememberCoroutineScope()

    var storedRecord by remember(record.id) { mutableStateOf<RideRecord?>(null) }
    var fitBytes by remember(record.id) { mutableStateOf<ByteArray?>(null) }
    var fitFile by remember(record.id) { mutableStateOf<File?>(null) }
    var isSavingHealth by remember(record.id) { mutableStateOf(false) }
    var healthMessage by remember(record.id) { mutableStateOf<String?>(null) }
    var isUploadingStrava by remember(record.id) { mutableStateOf(false) }
    var stravaMessage by remember(record.id) { mutableStateOf<String?>(null) }
    var ghostShareMessage by remember(record.id) { mutableStateOf<String?>(null) }

    val activeRecord = storedRecord ?: record

    suspend fun saveToHealth() {
        val current = storedRecord ?: record
        isSavingHealth = true
        val result = deps.healthService.saveRide(current, profile.attachVirtualRouteToHealth)
        result.onSuccess { sessionId ->
            val updated = current.copy(savedToHealth = true, healthSessionId = sessionId)
            storedRecord = updated
            deps.historyStore.updateRide(updated)
            healthMessage = "Saved to Health Connect!"
        }.onFailure { err ->
            healthMessage = err.localizedMessage ?: "Failed to save to Health Connect"
        }
        isSavingHealth = false
    }

    suspend fun uploadToStrava() {
        val current = storedRecord ?: record
        isUploadingStrava = true
        val data = fitBytes ?: deps.historyStore.fitData(current)
        val result = deps.stravaService.uploadRide(current, data, profile.stravaSportType)
        result.onSuccess { actId ->
            val updated = current.copy(stravaActivityId = actId)
            storedRecord = updated
            deps.historyStore.updateRide(updated)
            stravaMessage = "Uploaded! Activity #$actId"
        }.onFailure { err ->
            stravaMessage = err.localizedMessage ?: "Strava upload failed"
        }
        isUploadingStrava = false
    }

    LaunchedEffect(record.id) {
        if (storedRecord == null) {
            val (saved, bytes) = deps.historyStore.saveRide(record)
            storedRecord = saved
            fitBytes = bytes
            fitFile = deps.historyStore.fitFile(saved)

            if (profile.autoSaveHealth && healthState.isAvailable) {
                launch { saveToHealth() }
            }
            if (profile.autoUploadStrava && stravaState.isConnected) {
                launch { uploadToStrava() }
            }
        }
    }

    val sheetShape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier
            .padding(20.dp)
            .widthIn(max = 620.dp)
            .heightIn(max = 760.dp)
            .clip(sheetShape)
            .background(Color(0xFF121724))
            .border(1.dp, Color.White.copy(alpha = 0.14f), sheetShape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Trophy header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = Color(0xFFFFD54F),
                    modifier = Modifier.size(42.dp)
                )
                Text(
                    text = "Ride Complete",
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = activeRecord.routeName,
                    color = BayRideColors.Cyan,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                activeRecord.workoutName?.let { workout ->
                    Text(
                        text = workout,
                        color = BayRideColors.Orange,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
                if (activeRecord.usedSimulator) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(BayRideColors.Cyan.copy(alpha = 0.20f))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Recorded with Virtual Simulator",
                            color = BayRideColors.Cyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 12-tile 3-column metrics grid
            val tiles = listOf(
                "DURATION" to activeRecord.formattedDuration,
                "DISTANCE" to profile.formatDistance(activeRecord.totalDistanceMeters),
                "ELEV GAIN" to profile.formatElevation(activeRecord.totalElevationGainMeters),
                "AVG POWER" to "${activeRecord.averagePowerWatts} W",
                "NORM POWER" to "${activeRecord.normalizedPowerWatts} W",
                "MAX POWER" to "${activeRecord.maxPowerWatts} W",
                "IF / TSS" to String.format(Locale.US, "%.2f / %.0f", activeRecord.intensityFactor, activeRecord.tss),
                "AVG CAD" to String.format(Locale.US, "%.0f rpm", activeRecord.averageCadenceRPM),
                "AVG HR" to (activeRecord.averageHeartRateBPM?.let { "$it bpm" } ?: "--"),
                "AVG SPEED" to profile.formatSpeed(activeRecord.averageSpeedMPS, includeUnit = true),
                "CALORIES" to String.format(Locale.US, "%.0f kcal", activeRecord.totalCalories),
                "SAMPLES" to "${activeRecord.samples.size} s"
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tiles.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { (label, value) ->
                            StatTile(label = label, value = value, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Ghost Race Result card
            activeRecord.ghostSummary?.let { summary ->
                GhostRaceResultCard(summary = summary)
            }

            // Completed Segments list
            val completedSegs = activeRecord.completedSegments.orEmpty()
            if (completedSegs.isNotEmpty()) {
                CompletedSegmentsSummaryCard(
                    segments = completedSegs,
                    onOpenLeaderboard = { segId -> deps.openStravaLeaderboard(segId) }
                )
            }

            // Integrations cards
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Health Connect card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (activeRecord.savedToHealth) Icons.Rounded.CheckCircle else Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = if (activeRecord.savedToHealth) BayRideColors.Green else BayRideColors.Pink,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Health Connect",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = healthMessage
                                ?: if (activeRecord.savedToHealth) "Saved with cycling telemetry" else healthState.statusMessage,
                            color = BayRideColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    when {
                        isSavingHealth -> CircularProgressIndicator(
                            color = BayRideColors.Pink,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        !activeRecord.savedToHealth -> Button(
                            onClick = { scope.launch { saveToHealth() } },
                            enabled = healthState.isAvailable,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BayRideColors.Pink,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                // Strava (.FIT Upload) card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (activeRecord.stravaActivityId != null) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.ArrowCircleUp
                        },
                        contentDescription = null,
                        tint = if (activeRecord.stravaActivityId != null) BayRideColors.Green else BayRideColors.Orange,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Strava (.FIT Upload)",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stravaMessage
                                ?: if (activeRecord.stravaActivityId != null) "Uploaded successfully" else stravaState.statusMessage,
                            color = BayRideColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val actId = activeRecord.stravaActivityId
                    when {
                        isUploadingStrava -> CircularProgressIndicator(
                            color = BayRideColors.Orange,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        actId != null -> OutlinedButton(
                            onClick = {
                                deps.openExternalUrl("https://www.strava.com/activities/$actId")
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = BayRideColors.Orange,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Open", color = BayRideColors.Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        else -> Button(
                            onClick = { scope.launch { uploadToStrava() } },
                            enabled = stravaState.isConnected,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BayRideColors.Orange,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Upload", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                // Export .FIT share button
                fitFile?.let { file ->
                    val byteCount = fitBytes?.size ?: file.length().toInt()
                    Button(
                        onClick = { deps.shareFitFile(file) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.08f),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Export .FIT File ($byteCount bytes)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Share Ghost (.bayride-ghost) button — local BayRide rides only
                if (activeRecord.samples.size >= 2) {
                    Button(
                        onClick = {
                            val track = GhostEngine.fromLocalRide(activeRecord)
                            if (track != null) {
                                deps.shareGhostFile(track)
                                    .onSuccess { ghostShareMessage = null }
                                    .onFailure { err -> ghostShareMessage = err.message ?: "Unable to share ghost." }
                            } else {
                                ghostShareMessage = "Not enough samples to create a ghost file."
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BayRideColors.Purple.copy(alpha = 0.22f),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = BayRideColors.Purple,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Share Ghost (.bayride-ghost)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    ghostShareMessage?.let { msg ->
                        Text(
                            text = msg,
                            color = BayRideColors.Orange,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Done button
            Button(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BayRideColors.Cyan,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "Done",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(vertical = 11.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            color = BayRideColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun GhostRaceResultCard(
    summary: GhostRaceSummary,
    modifier: Modifier = Modifier
) {
    val accent = if (summary.didWin) BayRideColors.Green else BayRideColors.Purple
    val deltaText = SegmentTimeParser.formatAheadBehindDelta(summary.deltaSeconds)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = if (summary.didWin) Icons.Rounded.EmojiEvents else Icons.AutoMirrored.Rounded.DirectionsBike,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(28.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (summary.didWin) "GHOST DEFEATED" else "GHOST RACE RESULT",
                color = accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp
            )
            Text(
                text = summary.ghostName,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "You ${RideRecord.formatDuration(summary.riderTotalSeconds)} • Ghost ${RideRecord.formatDuration(summary.ghostTotalSeconds)}",
                color = BayRideColors.TextSecondary,
                fontSize = 11.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.24f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = deltaText,
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

@Composable
internal fun CompletedSegmentsSummaryCard(
    segments: List<CompletedSegmentEffort>,
    onOpenLeaderboard: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Terrain,
                contentDescription = null,
                tint = BayRideColors.Orange,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "COMPLETED SEGMENTS (${segments.size})",
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }

        segments.forEach { seg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.28f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = seg.name,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = RideRecord.formatDuration(seg.elapsedSeconds),
                            color = BayRideColors.Cyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        seg.deltaVsPrSeconds?.let { d ->
                            Text(
                                text = "PR ${SegmentTimeParser.formatDelta(d)}",
                                color = if (d >= 0.0) BayRideColors.Green else BayRideColors.Red,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        seg.deltaVsKomSeconds?.let { d ->
                            Text(
                                text = "KOM ${SegmentTimeParser.formatDelta(d)}",
                                color = if (d >= 0.0) BayRideColors.Green else BayRideColors.Orange,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
                seg.stravaSegmentId?.takeIf { it > 0L }?.let { segId ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(BayRideColors.Orange.copy(alpha = 0.20f))
                            .clickable { onOpenLeaderboard(segId) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Leaderboard",
                            color = BayRideColors.Orange,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Strava leaderboard",
                            tint = BayRideColors.Orange,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }
        }
    }
}
