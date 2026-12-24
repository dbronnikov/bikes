package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.model.ElevationBin
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import com.bayride.app.ui.components.ElevationSparklineCanvas
import com.bayride.app.ui.theme.BayRideColors
import java.util.Locale
import kotlin.math.max

internal fun resampleRouteBins(route: TrailRoute, bins: Int): List<ElevationBin> {
    val pts = route.points
    if (pts.isEmpty() || bins < 2) return emptyList()
    if (pts.size == 1) {
        return List(bins) { idx ->
            ElevationBin(
                distanceMeters = 0.0,
                elevationMeters = pts[0].elevationMeters,
                gradePercent = 0.0,
                fraction = idx.toDouble() / (bins - 1).toDouble()
            )
        }
    }
    val total = max(1.0, route.totalDistanceMeters)
    val result = ArrayList<ElevationBin>(bins)
    var cursor = 0
    for (i in 0 until bins) {
        val frac = i.toDouble() / (bins - 1).toDouble()
        val targetDist = frac * total
        while (cursor < pts.size - 2 && pts[cursor + 1].distanceMeters < targetDist) {
            cursor++
        }
        val p0 = pts[cursor]
        val p1 = pts[(cursor + 1).coerceAtMost(pts.lastIndex)]
        val seg = max(1e-6, p1.distanceMeters - p0.distanceMeters)
        val t = ((targetDist - p0.distanceMeters) / seg).coerceIn(0.0, 1.0)
        val elev = p0.elevationMeters + (p1.elevationMeters - p0.elevationMeters) * t
        val grade = p0.gradePercent + (p1.gradePercent - p0.gradePercent) * t
        result.add(
            ElevationBin(
                distanceMeters = targetDist,
                elevationMeters = elev,
                gradePercent = grade,
                fraction = frac
            )
        )
    }
    return result
}

internal fun surfaceIcon(surfaceType: SurfaceType): ImageVector = when (surfaceType) {
    SurfaceType.pavedSmooth -> Icons.Rounded.Route
    SurfaceType.pavedRough -> Icons.Rounded.Terrain
    SurfaceType.gravel -> Icons.Rounded.Landscape
    SurfaceType.dirt -> Icons.Rounded.Forest
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RouteCard(
    route: TrailRoute,
    profile: RiderProfile,
    onClick: () -> Unit,
    onDeleteCustom: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val profileBins = remember(route.id, route.points.size) {
        resampleRouteBins(route, 50)
    }
    val difficultyColor = Color(route.difficulty.colorArgb)
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    if (route.isCustom && onDeleteCustom != null) {
                        menuExpanded = true
                    }
                }
            ),
        shape = RoundedCornerShape(20.dp),
        color = BayRideColors.CardBg,
        border = BorderStroke(1.dp, BayRideColors.HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = route.region.uppercase(Locale.US),
                            color = BayRideColors.Cyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(BayRideColors.Green.copy(alpha = 0.22f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = route.elevationBadge,
                                color = BayRideColors.Green,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        if (route.isCustom) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(BayRideColors.Purple.copy(alpha = 0.30f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "GPX",
                                    color = BayRideColors.Purple,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Text(
                        text = route.name,
                        color = BayRideColors.TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = route.subtitle,
                        color = BayRideColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(difficultyColor.copy(alpha = 0.20f))
                            .border(1.dp, difficultyColor.copy(alpha = 0.60f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = route.difficulty.displayName,
                            color = difficultyColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (route.isCustom && onDeleteCustom != null) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Route options",
                                    tint = BayRideColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                containerColor = BayRideColors.SheetBg
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Delete Custom Route",
                                            color = BayRideColors.Red
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = null,
                                            tint = BayRideColors.Red
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onDeleteCustom()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            ElevationSparklineCanvas(
                bins = profileBins,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clip(RoundedCornerShape(10.dp))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RouteStatItem(
                    label = "DISTANCE",
                    value = profile.formatDistance(route.totalDistanceMeters, decimals = 1)
                )
                RouteStatItem(
                    label = "ELEV GAIN",
                    value = profile.formatElevation(route.totalElevationGainMeters)
                )
                RouteStatItem(
                    label = "MAX GRADE",
                    value = String.format(Locale.US, "%.1f%%", route.maxGradePercent)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.08f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = surfaceIcon(route.surfaceType),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = route.surfaceType.shortName,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteStatItem(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = BayRideColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
        Text(
            text = value,
            color = BayRideColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
