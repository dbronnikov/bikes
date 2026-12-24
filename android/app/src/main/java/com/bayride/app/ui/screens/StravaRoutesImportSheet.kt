package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.model.ImportedStravaRoute
import com.bayride.app.model.StravaRouteSummary
import com.bayride.app.ui.theme.BayRideColors
import kotlinx.coroutines.launch

/**
 * Modal bottom sheet letting connected Strava athletes browse and import their Strava routes
 * (along with matched Strava route segments) directly into BayRide.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StravaRoutesImportSheet(
    deps: BayRideUiDependencies,
    onImported: (ImportedStravaRoute) -> Unit,
    onDismiss: () -> Unit
) {
    val profile by deps.profile.collectAsStateWithLifecycle()
    val strava by deps.stravaService.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isLoading by remember { mutableStateOf(false) }
    var isUpgradingScope by remember { mutableStateOf(false) }
    var importingRouteId by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun refreshRoutes(force: Boolean) {
        if (!strava.isConnected) return
        scope.launch {
            isLoading = true
            errorMessage = null
            deps.stravaService.fetchAthleteRoutes(forceRefresh = force)
                .onFailure { err ->
                    errorMessage = err.message ?: "Unable to fetch Strava routes."
                }
            isLoading = false
        }
    }

    LaunchedEffect(strava.isConnected, strava.needsScopeUpgrade) {
        if (strava.isConnected && !strava.needsScopeUpgrade) {
            isUpgradingScope = false
            refreshRoutes(force = false)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BayRideColors.SheetBg,
        contentColor = BayRideColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            // Sheet header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = BayRideColors.Cyan, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = BayRideColors.Orange,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Strava Routes",
                        color = BayRideColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = { refreshRoutes(force = true) },
                    enabled = strava.isConnected && !isLoading
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = BayRideColors.Orange,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Strava routes",
                            tint = if (strava.isConnected) BayRideColors.Orange else BayRideColors.TextSecondary
                        )
                    }
                }
            }

            errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = BayRideColors.Red.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, BayRideColors.Red.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = err,
                        color = BayRideColors.Red,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when {
                !strava.isConnected -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = BayRideColors.Orange,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "Connect Strava to Import Routes",
                            color = BayRideColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sign in to Strava from Settings (or tap below) to import your saved cycling routes with segments.",
                            color = BayRideColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        Button(
                            onClick = {
                                onDismiss()
                                deps.setSelectedTab(3)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BayRideColors.Orange,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open Strava Settings", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                strava.needsScopeUpgrade -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Permission Upgrade Needed",
                            color = BayRideColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Reconnect Strava to grant read_all permissions for your routes and starred segments.",
                            color = BayRideColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        Button(
                            onClick = {
                                isUpgradingScope = true
                                deps.launchStravaOAuth()
                            },
                            enabled = !isUpgradingScope,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BayRideColors.Orange,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (isUpgradingScope) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Upgrade Permissions", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                strava.stravaRoutes.isEmpty() && !isLoading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Route,
                            contentDescription = null,
                            tint = BayRideColors.TextSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No Strava routes found",
                            color = BayRideColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Create or star a route on Strava, then tap refresh.",
                            color = BayRideColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 500.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(strava.stravaRoutes, key = { it.effectiveId }) { item ->
                            StravaRouteRow(
                                routeSummary = item,
                                distanceLabel = profile.formatDistance(item.distance, decimals = 1),
                                elevationLabel = profile.formatElevation(item.elevationGain),
                                isImporting = importingRouteId == item.effectiveId,
                                onImport = {
                                    scope.launch {
                                        importingRouteId = item.effectiveId
                                        errorMessage = null
                                        deps.stravaService.importStravaRoute(item.effectiveId)
                                            .onSuccess { imported ->
                                                deps.historyStore.addCustomRoute(imported.route)
                                                onImported(imported)
                                            }
                                            .onFailure { err ->
                                                errorMessage = err.message ?: "Failed to import Strava route."
                                            }
                                        importingRouteId = null
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StravaRouteRow(
    routeSummary: StravaRouteSummary,
    distanceLabel: String,
    elevationLabel: String,
    isImporting: Boolean,
    onImport: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BayRideColors.Orange.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terrain,
                    contentDescription = null,
                    tint = BayRideColors.Orange,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = routeSummary.name,
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val segCount = routeSummary.segments.size
                val segText = if (segCount > 0) " • $segCount segment${if (segCount == 1) "" else "s"}" else ""
                Text(
                    text = "$distanceLabel • $elevationLabel$segText",
                    color = BayRideColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            Button(
                onClick = onImport,
                enabled = !isImporting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BayRideColors.Orange,
                    contentColor = Color.Black
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
