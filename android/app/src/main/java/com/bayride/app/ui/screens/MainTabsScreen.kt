package com.bayride.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.bluetooth.DeviceCatalog
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.model.SensorSlot
import com.bayride.app.model.WorkoutLibrary
import com.bayride.app.ui.theme.BayRideColors

private data class MainTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector
)

private val phoneTabs = listOf(
    MainTabItem(0, "Routes", Icons.Rounded.Map),
    MainTabItem(1, "Workouts", Icons.Rounded.Bolt),
    MainTabItem(2, "History", Icons.Rounded.History),
    MainTabItem(3, "Sensors", Icons.Rounded.Sensors)
)

private val wideSidebarTabs = phoneTabs + MainTabItem(4, "Devices", Icons.Rounded.DevicesOther)

@Composable
fun MainTabsScreen(deps: BayRideUiDependencies) {
    val selectedTab by deps.selectedTab.collectAsStateWithLifecycle()
    val allRoutes by deps.allRoutes.collectAsStateWithLifecycle()
    val history by deps.historyStore.state.collectAsStateWithLifecycle()
    var selectedRideDetailId by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = selectedTab == 2 && selectedRideDetailId != null) {
        selectedRideDetailId = null
    }
    BackHandler(enabled = selectedTab == 4) {
        deps.setSelectedTab(3)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
    ) {
        val isWide = maxWidth >= 760.dp

        val detailContent: @Composable () -> Unit = {
            when (selectedTab) {
                0 -> RouteBrowserScreen(deps = deps)
                1 -> WorkoutLibraryScreen(deps = deps)
                2 -> {
                    val rideId = selectedRideDetailId
                    if (rideId != null) {
                        RideDetailScreen(
                            rideId = rideId,
                            deps = deps,
                            onBack = { selectedRideDetailId = null }
                        )
                    } else {
                        RideHistoryScreen(
                            deps = deps,
                            onRideSelected = { id -> selectedRideDetailId = id }
                        )
                    }
                }
                3 -> SensorsAndSettingsScreen(
                    deps = deps,
                    onOpenDeviceCatalog = { deps.setSelectedTab(4) }
                )
                4 -> DeviceCatalogScreen(
                    onBack = if (isWide) null else ({ deps.setSelectedTab(3) })
                )
                else -> RouteBrowserScreen(deps = deps)
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                SidebarNavigation(
                    selectedTab = selectedTab,
                    routeCount = allRoutes.size,
                    workoutCount = WorkoutLibrary.builtInWorkouts.size,
                    historyCount = history.rides.size,
                    deviceCount = DeviceCatalog.allProfiles.size,
                    deps = deps,
                    onSelectTab = { idx ->
                        if (idx != 2 || selectedTab == 2) selectedRideDetailId = null
                        deps.setSelectedTab(idx)
                    }
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.07f))
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    detailContent()
                }
            }
        } else {
            Scaffold(
                containerColor = BayRideColors.BgBottom,
                bottomBar = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.08f))
                        )
                        NavigationBar(
                            containerColor = BayRideColors.BgTop,
                            tonalElevation = 0.dp
                        ) {
                            phoneTabs.forEach { tab ->
                                val isSelected = selectedTab == tab.index ||
                                    (tab.index == 3 && selectedTab == 4)
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        if (tab.index == 2 && selectedTab == 2) {
                                            selectedRideDetailId = null
                                        } else if (tab.index != 2) {
                                            selectedRideDetailId = null
                                        }
                                        deps.setSelectedTab(tab.index)
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = BayRideColors.Cyan,
                                        selectedTextColor = BayRideColors.Cyan,
                                        indicatorColor = BayRideColors.Cyan.copy(alpha = 0.16f),
                                        unselectedIconColor = BayRideColors.TextSecondary,
                                        unselectedTextColor = BayRideColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BayRideColors.BackgroundBrush)
                        .padding(innerPadding)
                ) {
                    detailContent()
                }
            }
        }
    }
}

@Composable
private fun SidebarNavigation(
    selectedTab: Int,
    routeCount: Int,
    workoutCount: Int,
    historyCount: Int,
    deviceCount: Int,
    deps: BayRideUiDependencies,
    onSelectTab: (Int) -> Unit
) {
    val bt by deps.bluetooth.state.collectAsStateWithLifecycle()
    val eco by deps.bleEcosystem.collectAsStateWithLifecycle()
    val sim by deps.simulator.state.collectAsStateWithLifecycle()
    val bridge by deps.bridgeState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .width(236.dp)
            .fillMaxHeight()
            .background(
                Brush.verticalGradient(
                    colors = listOf(BayRideColors.BgTop, Color(0xFF050810))
                )
            )
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Brand Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(BayRideColors.Cyan, Color(0xFF0073F5))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.DirectionsBike,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column {
                Text(
                    text = "BayRide",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Android Edition",
                    color = BayRideColors.Cyan.copy(alpha = 0.88f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        wideSidebarTabs.forEach { tab ->
            val isSelected = selectedTab == tab.index
            val badge: Int? = when (tab.index) {
                0 -> routeCount
                1 -> workoutCount
                2 -> historyCount.takeIf { it > 0 }
                4 -> deviceCount
                else -> null
            }
            val displayLabel = when (tab.index) {
                3 -> "Sensors & Settings"
                4 -> "Supported Devices"
                else -> tab.label
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectTab(tab.index) },
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) BayRideColors.Cyan.copy(alpha = 0.14f) else Color.Transparent,
                border = if (isSelected) BorderStroke(1.dp, BayRideColors.Cyan.copy(alpha = 0.32f)) else null
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = displayLabel,
                        tint = if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.68f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = displayLabel,
                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.82f),
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    badge?.let { count ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) BayRideColors.Cyan.copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "$count",
                                color = if (isSelected) BayRideColors.Cyan else BayRideColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Live Sensor Status Card (matching MacMainView.swift)
        val hasPower = eco.hasAnyPowerSource || bt.bikeState.isConnected
        val primaryDevice = eco.connectedDevices[SensorSlot.controllableTrainer]
            ?: eco.connectedDevices[SensorSlot.powerMeter]
        val cardTitle = when {
            hasPower -> primaryDevice?.name ?: bt.connectedBikeName ?: eco.powerSourceLabel
            sim.isEnabled -> "Virtual Simulator Ready"
            else -> "No Sensor Connected"
        }
        val cardIcon = when {
            hasPower -> primaryDevice?.let { deviceCategoryIcon(it.category) } ?: Icons.AutoMirrored.Rounded.DirectionsBike
            sim.isEnabled -> Icons.Rounded.AutoAwesome
            else -> Icons.Rounded.SensorsOff
        }
        val cardColor = when {
            hasPower -> BayRideColors.Green
            sim.isEnabled -> BayRideColors.Cyan
            else -> BayRideColors.Orange
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelectTab(3) },
            shape = RoundedCornerShape(12.dp),
            color = Color.White.copy(alpha = 0.06f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = cardIcon,
                        contentDescription = null,
                        tint = cardColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = cardTitle,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = BayRideColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hasPower) {
                        val proto = eco.activeProtocolBadge.ifBlank { if (bt.hasFtmsControl) "FTMS" else "" }
                        if (proto.isNotBlank()) {
                            ProtocolBadgeLabel(label = proto, compact = true)
                        }
                    } else if (sim.isEnabled) {
                        ProtocolBadgeLabel(label = "SIM", color = BayRideColors.Cyan, compact = true)
                    }

                    bt.heartRateBPM?.let { bpm ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = BayRideColors.Pink,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "$bpm bpm",
                                color = BayRideColors.Pink,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (bridge.isEnabled && bridge.isActive) {
                        ProtocolBadgeLabel(label = "BRIDGE", color = BayRideColors.Cyan, compact = true)
                    }
                }
            }
        }
    }
}
