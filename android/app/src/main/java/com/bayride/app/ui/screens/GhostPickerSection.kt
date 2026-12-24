package com.bayride.app.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.model.GhostSelection
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteSegment
import com.bayride.app.ui.theme.BayRideColors
import java.io.InputStream
import java.util.Locale
import kotlin.math.max

/**
 * Ghost racer selector section used inside [RouteLaunchSheet].
 * Supports: Off, My Strava PR, Last Strava Effort, Local Best, KOM Pacer, QOM Pacer,
 * Custom Goal (target time or target W/kg), and Import Friend Ghost (SAF picker).
 */
@Composable
fun GhostPickerSection(
    selection: GhostSelection,
    onSelectionChange: (GhostSelection) -> Unit,
    profile: RiderProfile,
    primarySegment: RouteSegment?,
    localBestGhost: GhostTrack?,
    isStravaConnected: Boolean,
    isStravaSubscriber: Boolean,
    stravaEffortMessage: String?,
    isLoadingGhost: Boolean,
    onImportGhostStream: (InputStream, String) -> Result<GhostTrack>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var importedTrack by remember { mutableStateOf<GhostTrack?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var customUseWkg by remember { mutableStateOf(false) }
    var customMinutes by remember(primarySegment?.id) {
        val defaultSec = primarySegment?.prElapsedSeconds
            ?: primarySegment?.komElapsedSeconds?.times(1.35)
            ?: 1800.0
        mutableDoubleStateOf((defaultSec / 60.0).coerceIn(1.0, 240.0))
    }
    var customWkg by remember(profile.ftpWatts, profile.riderWeightKg) {
        val ftpWkg = (profile.ftpWatts.toDouble() / max(35.0, profile.riderWeightKg))
        mutableDoubleStateOf((ftpWkg * 0.90).coerceIn(1.0, 7.0))
    }

    val ghostFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importError = null
        try {
            val fileName = resolveGhostDisplayName(context, uri) ?: "friend.bayride-ghost"
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected ghost file.")
            stream.use { onImportGhostStream(it, fileName) }
                .onSuccess { track ->
                    importedTrack = track
                    onSelectionChange(GhostSelection.Imported(track))
                }
                .onFailure { err ->
                    importError = err.message ?: "Unable to parse ghost file."
                }
        } catch (t: Throwable) {
            importError = t.message ?: "Unable to import ghost file."
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "GHOST RACER",
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            if (isLoadingGhost) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CircularProgressIndicator(
                        color = BayRideColors.Purple,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "Loading effort…",
                        color = BayRideColors.Purple,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Scrollable selector pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GhostChip(
                label = "Off",
                icon = Icons.Rounded.PersonOff,
                selected = selection is GhostSelection.Off,
                accent = BayRideColors.TextSecondary,
                onClick = { onSelectionChange(GhostSelection.Off) }
            )

            if (isStravaConnected && primarySegment?.stravaSegmentId != null) {
                GhostChip(
                    label = if (primarySegment.prElapsedSeconds != null) {
                        "My Strava PR (${RideRecord.formatDuration(primarySegment.prElapsedSeconds)})"
                    } else {
                        "My Strava PR"
                    },
                    icon = Icons.Rounded.EmojiEvents,
                    selected = selection is GhostSelection.MyStravaPR,
                    accent = BayRideColors.Orange,
                    onClick = { onSelectionChange(GhostSelection.MyStravaPR) }
                )
                GhostChip(
                    label = "Last Strava Effort",
                    icon = Icons.AutoMirrored.Rounded.DirectionsBike,
                    selected = selection is GhostSelection.LastStravaEffort,
                    accent = BayRideColors.Orange,
                    onClick = { onSelectionChange(GhostSelection.LastStravaEffort) }
                )
            }

            if (localBestGhost != null) {
                GhostChip(
                    label = "Local Best (${RideRecord.formatDuration(localBestGhost.totalElapsedSeconds)})",
                    icon = Icons.Rounded.History,
                    selected = selection is GhostSelection.LocalBest,
                    accent = BayRideColors.Green,
                    onClick = { onSelectionChange(GhostSelection.LocalBest()) }
                )
            }

            GhostChip(
                label = primarySegment?.komElapsedSeconds?.let {
                    "KOM Pacer (${RideRecord.formatDuration(it)})"
                } ?: "KOM Pacer",
                icon = Icons.AutoMirrored.Rounded.DirectionsBike,
                selected = selection is GhostSelection.KomPacer,
                accent = BayRideColors.Purple,
                onClick = { onSelectionChange(GhostSelection.KomPacer) }
            )

            GhostChip(
                label = primarySegment?.qomElapsedSeconds?.let {
                    "QOM Pacer (${RideRecord.formatDuration(it)})"
                } ?: "QOM Pacer",
                icon = Icons.AutoMirrored.Rounded.DirectionsBike,
                selected = selection is GhostSelection.QomPacer,
                accent = BayRideColors.Pink,
                onClick = { onSelectionChange(GhostSelection.QomPacer) }
            )

            GhostChip(
                label = "Custom Goal",
                icon = Icons.Rounded.Timer,
                selected = selection is GhostSelection.CustomTargetTime || selection is GhostSelection.CustomTargetWkg,
                accent = BayRideColors.Cyan,
                onClick = {
                    if (customUseWkg) {
                        onSelectionChange(GhostSelection.CustomTargetWkg(customWkg))
                    } else {
                        onSelectionChange(GhostSelection.CustomTargetTime(customMinutes * 60.0))
                    }
                }
            )

            GhostChip(
                label = importedTrack?.let { "Friend: ${it.name}" } ?: "Import Friend Ghost",
                icon = if (importedTrack != null) Icons.Rounded.PersonOutline else Icons.Rounded.FileUpload,
                selected = selection is GhostSelection.Imported,
                accent = BayRideColors.Purple,
                onClick = {
                    ghostFileLauncher.launch(
                        arrayOf(
                            "application/json",
                            "application/gpx+xml",
                            "application/xml",
                            "text/xml",
                            "application/octet-stream",
                            "*/*"
                        )
                    )
                }
            )
        }

        // Custom Goal inline controls
        if (selection is GhostSelection.CustomTargetTime || selection is GhostSelection.CustomTargetWkg) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = BayRideColors.Cyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, BayRideColors.Cyan.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ModeTogglePill(
                            label = "Target Time",
                            icon = Icons.Rounded.Timer,
                            selected = !customUseWkg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                customUseWkg = false
                                onSelectionChange(GhostSelection.CustomTargetTime(customMinutes * 60.0))
                            }
                        )
                        ModeTogglePill(
                            label = "Target W/kg",
                            icon = Icons.Rounded.Bolt,
                            selected = customUseWkg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                customUseWkg = true
                                onSelectionChange(GhostSelection.CustomTargetWkg(customWkg))
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (customUseWkg) "Steady pace target" else "Finish time target",
                            color = BayRideColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StepCircleButton(Icons.Rounded.Remove, "Decrease goal") {
                                if (customUseWkg) {
                                    customWkg = (customWkg - 0.1).coerceIn(1.0, 7.0)
                                    onSelectionChange(GhostSelection.CustomTargetWkg(customWkg))
                                } else {
                                    customMinutes = (customMinutes - 0.5).coerceIn(1.0, 240.0)
                                    onSelectionChange(GhostSelection.CustomTargetTime(customMinutes * 60.0))
                                }
                            }
                            Text(
                                text = if (customUseWkg) {
                                    String.format(Locale.US, "%.1f W/kg", customWkg)
                                } else {
                                    RideRecord.formatDuration(customMinutes * 60.0)
                                },
                                color = BayRideColors.Cyan,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            StepCircleButton(Icons.Rounded.Add, "Increase goal") {
                                if (customUseWkg) {
                                    customWkg = (customWkg + 0.1).coerceIn(1.0, 7.0)
                                    onSelectionChange(GhostSelection.CustomTargetWkg(customWkg))
                                } else {
                                    customMinutes = (customMinutes + 0.5).coerceIn(1.0, 240.0)
                                    onSelectionChange(GhostSelection.CustomTargetTime(customMinutes * 60.0))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active ghost summary card (all selection types, matching iOS)
        if (selection !is GhostSelection.Off) {
            val (summaryTitle, summaryMeta, summaryIcon) = when (selection) {
                is GhostSelection.Imported -> {
                    val t = selection.track
                    Triple(
                        t.name,
                        "${profile.formatDistance(t.totalDistanceMeters, decimals = 2)} • ${RideRecord.formatDuration(t.totalElapsedSeconds)}" +
                            (t.averagePowerWatts?.let { " • ~${it} W" } ?: ""),
                        Icons.Rounded.PersonOutline
                    )
                }
                is GhostSelection.LocalBest -> {
                    val t = localBestGhost
                    Triple(
                        t?.name ?: "Local Best",
                        if (t != null) {
                            "${profile.formatDistance(t.totalDistanceMeters, decimals = 2)} • ${RideRecord.formatDuration(t.totalElapsedSeconds)}" +
                                (t.averagePowerWatts?.let { " • ~${it} W" } ?: "")
                        } else {
                            "Complete this route once to unlock Local Best ghost."
                        },
                        Icons.Rounded.History
                    )
                }
                is GhostSelection.KomPacer -> {
                    val seg = primarySegment
                    val komSec = seg?.komElapsedSeconds
                    Triple(
                        seg?.let { "KOM Pacer • ${it.name}" } ?: "KOM Pacer",
                        komSec?.let { "Target ${RideRecord.formatDuration(it)}" }
                            ?: "Physics pacer (Est. 5.2 W/kg)",
                        Icons.AutoMirrored.Rounded.DirectionsBike
                    )
                }
                is GhostSelection.QomPacer -> {
                    val seg = primarySegment
                    val qomSec = seg?.qomElapsedSeconds
                    Triple(
                        seg?.let { "QOM Pacer • ${it.name}" } ?: "QOM Pacer",
                        qomSec?.let { "Target ${RideRecord.formatDuration(it)}" }
                            ?: "Physics pacer (Est. 4.3 W/kg)",
                        Icons.AutoMirrored.Rounded.DirectionsBike
                    )
                }
                is GhostSelection.CustomTargetTime -> Triple(
                    selection.label,
                    "Target ${RideRecord.formatDuration(selection.targetSeconds)}",
                    Icons.Rounded.Timer
                )
                is GhostSelection.CustomTargetWkg -> {
                    val estW = (selection.targetWkg * profile.riderWeightKg).toInt()
                    Triple(
                        selection.label ?: String.format(Locale.US, "Goal %.1f W/kg", selection.targetWkg),
                        String.format(Locale.US, "Steady %.1f W/kg (~%d W)", selection.targetWkg, estW),
                        Icons.Rounded.Bolt
                    )
                }
                is GhostSelection.MyStravaPR -> Triple(
                    "My Strava PR",
                    primarySegment?.prElapsedSeconds?.let { "PR ${RideRecord.formatDuration(it)} • ${primarySegment.name}" }
                        ?: "Loads your fastest effort on launch",
                    Icons.Rounded.EmojiEvents
                )
                is GhostSelection.LastStravaEffort -> Triple(
                    "Last Strava Effort",
                    primarySegment?.let { "Most recent effort on ${it.name}" }
                        ?: "Loads your most recent effort on launch",
                    Icons.AutoMirrored.Rounded.DirectionsBike
                )
                is GhostSelection.SegmentEffort -> Triple(
                    selection.label,
                    "Strava segment effort stream",
                    Icons.AutoMirrored.Rounded.DirectionsBike
                )
                is GhostSelection.Off -> Triple("", "", Icons.Rounded.PersonOff)
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = BayRideColors.Purple.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, BayRideColors.Purple.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = summaryIcon,
                        contentDescription = null,
                        tint = BayRideColors.Purple,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summaryTitle,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = summaryMeta,
                            color = BayRideColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Clear",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onSelectionChange(GhostSelection.Off) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Subscriber / error notices
        if (isStravaConnected && !isStravaSubscriber &&
            (selection is GhostSelection.MyStravaPR || selection is GhostSelection.LastStravaEffort)
        ) {
            Text(
                text = "Strava Subscriber required for effort streams — falling back to physics pacer from PR time if available.",
                color = BayRideColors.Orange,
                fontSize = 11.sp
            )
        }
        stravaEffortMessage?.let { msg ->
            Text(
                text = msg,
                color = BayRideColors.Orange,
                fontSize = 11.sp
            )
        }
        importError?.let { err ->
            Text(
                text = err,
                color = BayRideColors.Red,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun GhostChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (selected) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent else Color.White.copy(alpha = 0.12f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else BayRideColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ModeTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) BayRideColors.Cyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
        border = BorderStroke(
            1.dp,
            if (selected) BayRideColors.Cyan else Color.White.copy(alpha = 0.10f)
        )
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) BayRideColors.Cyan else BayRideColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = if (selected) BayRideColors.Cyan else BayRideColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun StepCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f))
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(30.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = BayRideColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun resolveGhostDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
    } catch (_: Throwable) {
        uri.lastPathSegment
    }
}
