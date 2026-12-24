package com.bayride.app.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.contracts.BleEcosystemUiSnapshot
import com.bayride.app.contracts.BluetoothUiState
import com.bayride.app.contracts.BridgeUiSnapshot
import com.bayride.app.contracts.SimulatorUiState
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RouteRegionGroup
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SensorSlot
import com.bayride.app.model.TrailRoute
import com.bayride.app.ui.theme.BayRideColors

@Composable
fun RouteBrowserScreen(deps: BayRideUiDependencies) {
    val context = LocalContext.current
    val profile by deps.profile.collectAsStateWithLifecycle()
    val allRoutes by deps.allRoutes.collectAsStateWithLifecycle()
    val bluetooth by deps.bluetooth.state.collectAsStateWithLifecycle()
    val eco by deps.bleEcosystem.collectAsStateWithLifecycle()
    val bridge by deps.bridgeState.collectAsStateWithLifecycle()
    val simulator by deps.simulator.state.collectAsStateWithLifecycle()
    val history by deps.historyStore.state.collectAsStateWithLifecycle()

    var selectedRegion by remember { mutableStateOf(RouteRegionGroup.ALL) }
    var selectedDifficulty by remember { mutableStateOf<RouteDifficulty?>(null) }
    var searchText by remember { mutableStateOf("") }
    var routeToLaunch by remember { mutableStateOf<TrailRoute?>(null) }
    var routeToLaunchSegments by remember { mutableStateOf<List<RouteSegment>>(emptyList()) }
    var showStravaRoutesSheet by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }

    val availableRegions = remember(history.customRoutes.size) {
        buildList {
            add(RouteRegionGroup.ALL)
            add(RouteRegionGroup.SF_MARIN)
            add(RouteRegionGroup.PENINSULA)
            add(RouteRegionGroup.SOUTH_BAY)
            add(RouteRegionGroup.EAST_BAY)
            if (history.customRoutes.isNotEmpty()) add(RouteRegionGroup.CUSTOM)
        }
    }

    val filteredRoutes = remember(allRoutes, selectedRegion, selectedDifficulty, searchText) {
        val q = searchText.trim().lowercase()
        allRoutes.filter { route ->
            if (selectedRegion != RouteRegionGroup.ALL && route.regionGroup != selectedRegion) {
                return@filter false
            }
            if (selectedDifficulty != null && route.difficulty != selectedDifficulty) {
                return@filter false
            }
            if (q.isNotEmpty()) {
                return@filter route.name.lowercase().contains(q) ||
                    route.region.lowercase().contains(q) ||
                    route.subtitle.lowercase().contains(q)
            }
            true
        }
    }

    val routeFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val fileName = resolveDisplayName(context, uri) ?: "imported_route.gpx"
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected route file.")
            val result = stream.use { deps.importRouteStream(it, fileName) }
            result.onSuccess { importedRoute ->
                routeToLaunch = importedRoute
            }.onFailure { err ->
                importError = err.message ?: "Unable to parse route file."
            }
        } catch (t: Throwable) {
            importError = t.message ?: "Unable to import route file."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 360.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Header with title and Import GPX button
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Bay Area Routes",
                        color = BayRideColors.TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showStravaRoutesSheet = true },
                            shape = CircleShape,
                            color = BayRideColors.Orange.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BayRideColors.Orange.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = "Strava Routes",
                                    tint = BayRideColors.Orange,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Strava Routes",
                                    color = BayRideColors.Orange,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    routeFileLauncher.launch(
                                        arrayOf(
                                            "application/gpx+xml",
                                            "application/xml",
                                            "text/xml",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                },
                            shape = CircleShape,
                            color = BayRideColors.Cyan.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BayRideColors.Cyan.copy(alpha = 0.40f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileUpload,
                                    contentDescription = "Import GPX or FIT",
                                    tint = BayRideColors.Cyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "GPX / FIT",
                                    color = BayRideColors.Cyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Sensor readiness bar
            item(span = { GridItemSpan(maxLineSpan) }) {
                SensorStatusBar(
                    bluetooth = bluetooth,
                    eco = eco,
                    bridge = bridge,
                    simulator = simulator,
                    onClick = { deps.setSelectedTab(3) }
                )
            }

            // Interactive Bay Area MapLibre map header
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                ) {
                    BayAreaOverviewMap(
                        routes = filteredRoutes,
                        selectedRegionKey = selectedRegion.name,
                        onRouteTap = { routeToLaunch = it },
                        modifier = Modifier.fillMaxSize()
                    )

                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp),
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terrain,
                                contentDescription = null,
                                tint = BayRideColors.Green,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${filteredRoutes.size} of ${allRoutes.size} Routes • USGS 3DEP 1m LiDAR",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Search bar
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Search ${allRoutes.size} Bay Area routes…",
                            color = BayRideColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = BayRideColors.TextSecondary
                        )
                    },
                    trailingIcon = {
                        if (searchText.isNotEmpty()) {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = BayRideColors.TextSecondary
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BayRideColors.CardBg,
                        unfocusedContainerColor = BayRideColors.CardBg.copy(alpha = 0.85f),
                        focusedBorderColor = BayRideColors.Cyan.copy(alpha = 0.7f),
                        unfocusedBorderColor = BayRideColors.HairlineBorder,
                        focusedTextColor = BayRideColors.TextPrimary,
                        unfocusedTextColor = BayRideColors.TextPrimary,
                        cursorColor = BayRideColors.Cyan
                    )
                )
            }

            // Region + Difficulty filter chips
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableRegions.forEach { region ->
                        val isSel = selectedRegion == region
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { selectedRegion = region },
                            shape = CircleShape,
                            color = if (isSel) BayRideColors.Cyan else Color.White.copy(alpha = 0.08f)
                        ) {
                            Text(
                                text = region.displayName,
                                color = if (isSel) Color.Black else Color.White.copy(alpha = 0.88f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(20.dp)
                            .background(Color.White.copy(alpha = 0.22f))
                    )

                    RouteDifficulty.entries.forEach { diff ->
                        val isSel = selectedDifficulty == diff
                        val diffColor = Color(diff.colorArgb)
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    selectedDifficulty = if (isSel) null else diff
                                },
                            shape = CircleShape,
                            color = if (isSel) diffColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSel) diffColor else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = diff.displayName,
                                color = if (isSel) diffColor else Color.White.copy(alpha = 0.82f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            if (filteredRoutes.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = BayRideColors.CardBg.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, BayRideColors.HairlineBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No matching routes",
                                color = BayRideColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Try clearing your search or selecting another region.",
                                color = BayRideColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                items(filteredRoutes, key = { it.id }) { route ->
                    RouteCard(
                        route = route,
                        profile = profile,
                        onClick = { routeToLaunch = route },
                        onDeleteCustom = if (route.isCustom) {
                            { deps.historyStore.deleteCustomRoute(route.id) }
                        } else {
                            null
                        }
                    )
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    routeToLaunch?.let { route ->
        RouteLaunchSheet(
            route = route,
            deps = deps,
            initialWorkout = null,
            initialSegments = routeToLaunchSegments,
            onDismiss = {
                routeToLaunch = null
                routeToLaunchSegments = emptyList()
            }
        )
    }

    if (showStravaRoutesSheet) {
        StravaRoutesImportSheet(
            deps = deps,
            onImported = { imported ->
                showStravaRoutesSheet = false
                routeToLaunchSegments = imported.matchedSegments
                routeToLaunch = imported.route
            },
            onDismiss = { showStravaRoutesSheet = false }
        )
    }

    importError?.let { errorMsg ->
        AlertDialog(
            onDismissRequest = { importError = null },
            containerColor = BayRideColors.SheetBg,
            title = {
                Text(
                    text = "Route Import Failed",
                    color = BayRideColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = errorMsg,
                    color = BayRideColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { importError = null }) {
                    Text(text = "OK", color = BayRideColors.Cyan)
                }
            }
        )
    }
}

@Composable
private fun SensorStatusBar(
    bluetooth: BluetoothUiState,
    eco: BleEcosystemUiSnapshot,
    bridge: BridgeUiSnapshot,
    simulator: SimulatorUiState,
    onClick: () -> Unit
) {
    val hasPower = eco.hasAnyPowerSource || bluetooth.bikeState.isConnected
    val primaryDevice = eco.connectedDevices[SensorSlot.controllableTrainer]
        ?: eco.connectedDevices[SensorSlot.powerMeter]
    val (label, icon, accent) = when {
        hasPower -> Triple(
            primaryDevice?.name ?: bluetooth.connectedBikeName ?: eco.powerSourceLabel,
            primaryDevice?.let { deviceCategoryIcon(it.category) } ?: Icons.AutoMirrored.Rounded.DirectionsBike,
            BayRideColors.Green
        )
        simulator.isEnabled -> Triple(
            "Virtual Simulator Ready",
            Icons.Rounded.AutoAwesome,
            BayRideColors.Cyan
        )
        else -> Triple(
            "No Sensor Connected",
            Icons.Rounded.BluetoothDisabled,
            BayRideColors.Orange
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (hasPower) {
                val proto = eco.activeProtocolBadge.ifBlank { if (bluetooth.hasFtmsControl) "FTMS" else "" }
                if (proto.isNotBlank()) {
                    ProtocolBadgeLabel(label = proto, compact = true)
                }
            }

            if (bridge.isEnabled && bridge.isActive) {
                ProtocolBadgeLabel(label = "BRIDGE", color = BayRideColors.Cyan, compact = true)
            }

            val hr = bluetooth.heartRateBPM
            if (hr != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = BayRideColors.Pink,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "$hr bpm",
                        color = BayRideColors.Pink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (bluetooth.hrmState.isConnected) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = BayRideColors.Pink,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "HRM",
                        color = BayRideColors.Pink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Text(
                text = "Sensors",
                color = BayRideColors.TextSecondary,
                fontSize = 11.sp
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = BayRideColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String? {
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
