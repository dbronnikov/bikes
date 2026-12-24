package com.bayride.app.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.engine.GhostEngine
import com.bayride.app.model.GhostLiveState
import com.bayride.app.model.GhostSource
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideRecord
import com.bayride.app.model.SegmentTimeParser
import com.bayride.app.ui.theme.BayRideColors

/**
 * Floating dark-glass HUD pill displaying live ghost race status:
 * ghost name, source icon, ±time delta, ±meters gap, ahead/behind color state, and est. finish.
 */
@Composable
fun GhostDeltaPill(
    ghost: GhostTrack,
    ghostState: GhostLiveState,
    modifier: Modifier = Modifier
) {
    val isAhead = ghostState.isAhead
    val accentColor = if (isAhead) BayRideColors.Green else BayRideColors.Purple
    val badgeBg = if (isAhead) {
        BayRideColors.Green.copy(alpha = 0.22f)
    } else {
        BayRideColors.Purple.copy(alpha = 0.26f)
    }

    val deltaTimeText = SegmentTimeParser.formatAheadBehindDelta(ghostState.deltaSeconds)
    val deltaMetersText = GhostEngine.formatGapMeters(ghostState.deltaMeters)

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.86f))
            .border(1.2.dp, accentColor.copy(alpha = 0.65f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(badgeBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = ghostSourceIcon(ghost.source),
                contentDescription = ghost.source.displayName,
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(
                text = ghost.name,
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            ghostState.estimatedFinishSeconds?.takeIf { !ghostState.isFinished && it > 0.0 }?.let { eta ->
                Text(
                    text = "EST ${RideRecord.formatDuration(eta)}",
                    color = BayRideColors.TextSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(badgeBg)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (isAhead) "AHEAD $deltaTimeText" else "BEHIND $deltaTimeText",
                color = accentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
        }

        Text(
            text = deltaMetersText,
            color = if (isAhead) BayRideColors.Green.copy(alpha = 0.92f) else BayRideColors.Orange,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

internal fun ghostSourceIcon(source: GhostSource): ImageVector = when (source) {
    GhostSource.LocalHistory -> Icons.Rounded.History
    GhostSource.StravaEffort -> Icons.AutoMirrored.Rounded.DirectionsBike
    GhostSource.PhysicsTargetTime -> Icons.Rounded.Timer
    GhostSource.PhysicsTargetWkg -> Icons.Rounded.Bolt
    GhostSource.ImportedFile -> Icons.Rounded.PersonOutline
}
