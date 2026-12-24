package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.model.RideRecord
import com.bayride.app.ui.theme.BayRideColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RIDE_DATE_FORMATTER = DateTimeFormatter
    .ofPattern("MMM d, yyyy • h:mm a", Locale.US)
    .withZone(ZoneId.systemDefault())

@Composable
fun RideHistoryScreen(
    deps: BayRideUiDependencies,
    onRideSelected: (String) -> Unit
) {
    val profile by deps.profile.collectAsStateWithLifecycle()
    val history by deps.historyStore.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<RideRecord?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
    ) {
        Text(
            text = "Ride History",
            color = BayRideColors.TextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)
        )

        if (history.rides.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsBike,
                            contentDescription = null,
                            tint = BayRideColors.Cyan,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Text(
                        text = "No Rides Yet",
                        color = BayRideColors.TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Complete a Bay Area route or simulator demo ride to view stats, save to Health Connect, and upload to Strava.",
                        color = BayRideColors.TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(history.rides, key = { it.id }) { ride ->
                    RideHistoryRow(
                        ride = ride,
                        distanceLabel = profile.formatDistance(ride.totalDistanceMeters, decimals = 1),
                        onClick = { onRideSelected(ride.id) },
                        onDeleteClick = { pendingDelete = ride }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    pendingDelete?.let { ride ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = BayRideColors.SheetBg,
            title = {
                Text(
                    text = "Delete Ride?",
                    color = BayRideColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Remove \"${ride.routeName}\" from your local ride history?",
                    color = BayRideColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deps.historyStore.deleteRide(ride.id)
                        pendingDelete = null
                    }
                ) {
                    Text(text = "Delete", color = BayRideColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(text = "Cancel", color = BayRideColors.Cyan)
                }
            }
        )
    }
}

@Composable
private fun RideHistoryRow(
    ride: RideRecord,
    distanceLabel: String,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val formattedDate = remember(ride.startEpochMillis) {
        RIDE_DATE_FORMATTER.format(Instant.ofEpochMilli(ride.startEpochMillis))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = BayRideColors.CardBg,
        border = BorderStroke(1.dp, BayRideColors.HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = ride.routeName,
                        color = BayRideColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    ride.workoutName?.let { workout ->
                        Text(
                            text = workout,
                            color = BayRideColors.Orange,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formattedDate,
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ride",
                        tint = BayRideColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                RideMetaMetric(
                    icon = Icons.Rounded.Route,
                    value = distanceLabel,
                    color = Color.White.copy(alpha = 0.88f)
                )
                RideMetaMetric(
                    icon = Icons.Rounded.Timer,
                    value = ride.formattedDuration,
                    color = Color.White.copy(alpha = 0.88f)
                )
                RideMetaMetric(
                    icon = Icons.Rounded.Bolt,
                    value = "${ride.averagePowerWatts}W avg",
                    color = BayRideColors.Cyan
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncPill(
                    label = if (ride.savedToHealth) "Health ✓" else "Health Pending",
                    color = if (ride.savedToHealth) BayRideColors.Green else Color(0xFF94A3B8)
                )
                SyncPill(
                    label = if (ride.stravaActivityId != null) "Strava ✓" else "Strava Pending",
                    color = if (ride.stravaActivityId != null) BayRideColors.Orange else Color(0xFF94A3B8)
                )
                if (ride.usedSimulator) {
                    SyncPill(label = "SIM", color = BayRideColors.Cyan)
                }
            }
        }
    }
}

@Composable
private fun RideMetaMetric(
    icon: ImageVector,
    value: String,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = value,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SyncPill(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
