package com.bayride.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.bluetooth.DeviceCatalog
import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProfile
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.ui.theme.BayRideColors
import java.util.Locale
import kotlin.math.roundToInt

// Shared color/icon helpers used across DeviceCatalog, Sensors, RouteBrowser, RouteLaunch, TelemetryHUD, RideDetail

fun protocolBadgeColor(kind: DeviceProtocolKind): Color = when (kind) {
    DeviceProtocolKind.ftms -> BayRideColors.Green
    DeviceProtocolKind.antFEC -> BayRideColors.Orange
    DeviceProtocolKind.wahooLegacy -> BayRideColors.Cyan
    DeviceProtocolKind.cps -> Color(0xFFFFD54F)
    DeviceProtocolKind.csc -> Color(0xFF2DD4BF)
    DeviceProtocolKind.hrm -> BayRideColors.Pink
    DeviceProtocolKind.concept2PM5 -> Color(0xFF34D399)
    DeviceProtocolKind.keiserBroadcast -> Color(0xFF818CF8)
    DeviceProtocolKind.headwind -> Color(0xFF60A5FA)
    DeviceProtocolKind.sterzoSteering -> BayRideColors.Purple
    DeviceProtocolKind.zwiftController -> Color(0xFFFF7326)
    DeviceProtocolKind.coreTemp -> BayRideColors.Red
    DeviceProtocolKind.bleBridgePeripheral -> BayRideColors.Cyan
    DeviceProtocolKind.fitFileExchange -> Color(0xFF94A3B8)
    DeviceProtocolKind.echelonBLE -> Color(0xFF40C7FA)
    DeviceProtocolKind.electronicShifting -> Color(0xFFAD73FF)
    DeviceProtocolKind.cyclingRadar -> Color(0xFFFF5261)
    DeviceProtocolKind.muscleOxygen -> Color(0xFF2EE0B8)
    DeviceProtocolKind.tirePressure -> Color(0xFFF5B83D)
}

fun protocolBadgeColorForLabel(label: String): Color = when (label.uppercase(Locale.US)) {
    "SIM" -> BayRideColors.Cyan
    "FTMS" -> BayRideColors.Green
    "FE-C", "ANT+ FE-C" -> BayRideColors.Orange
    "WAHOO" -> Color(0xFF40BFFF)
    "PM", "CPS" -> Color(0xFFFFD54F)
    "VPWR" -> BayRideColors.Purple
    "CSC" -> Color(0xFF2DD4BF)
    "PM5" -> Color(0xFF34D399)
    "KEISER" -> Color(0xFF818CF8)
    "BRIDGE" -> BayRideColors.Cyan
    "HRM" -> BayRideColors.Pink
    "CORE" -> BayRideColors.Red
    "ECHELON" -> Color(0xFF40C7FA)
    "SHIFT" -> Color(0xFFAD73FF)
    "RADAR" -> Color(0xFFFF5261)
    "SMO2" -> Color(0xFF2EE0B8)
    "TPMS" -> Color(0xFFF5B83D)
    "HEADWIND" -> Color(0xFF60A5FA)
    "STERZO" -> BayRideColors.Purple
    "ZWIFT" -> Color(0xFFFF7326)
    else -> Color(0xFF94A3B8)
}

fun deviceCategoryColor(category: DeviceCategory): Color = when (category) {
    DeviceCategory.smartBike -> BayRideColors.Cyan
    DeviceCategory.smartTrainer -> BayRideColors.Green
    DeviceCategory.classicTrainer -> BayRideColors.Purple
    DeviceCategory.powerMeter -> Color(0xFFFFD54F)
    DeviceCategory.speedCadence -> Color(0xFF2DD4BF)
    DeviceCategory.heartRateMonitor -> BayRideColors.Pink
    DeviceCategory.bikeComputer -> BayRideColors.Orange
    DeviceCategory.accessory -> Color(0xFF34D399)
}

fun deviceCategoryIcon(category: DeviceCategory): ImageVector = when (category) {
    DeviceCategory.smartBike -> Icons.AutoMirrored.Rounded.DirectionsBike
    DeviceCategory.smartTrainer -> Icons.Rounded.PedalBike
    DeviceCategory.classicTrainer -> Icons.Rounded.Tune
    DeviceCategory.powerMeter -> Icons.Rounded.Bolt
    DeviceCategory.speedCadence -> Icons.Rounded.Speed
    DeviceCategory.heartRateMonitor -> Icons.Rounded.Favorite
    DeviceCategory.bikeComputer -> Icons.Rounded.TabletMac
    DeviceCategory.accessory -> Icons.Rounded.Sensors
}

@Composable
fun ProtocolBadge(
    protocolKind: DeviceProtocolKind,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    ProtocolBadgeLabel(
        label = protocolKind.badgeLabel,
        color = protocolBadgeColor(protocolKind),
        compact = compact,
        modifier = modifier
    )
}

@Composable
fun ProtocolBadgeLabel(
    label: String,
    color: Color = protocolBadgeColorForLabel(label),
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.22f))
            .border(0.75.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(
                horizontal = if (compact) 6.dp else 7.dp,
                vertical = if (compact) 2.dp else 3.dp
            )
    ) {
        Text(
            text = label,
            color = color,
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.3.sp,
            maxLines = 1
        )
    }
}

@Composable
fun DeviceCatalogScreen(
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var searchText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<DeviceCategory?>(null) }
    var expandedIds by remember { mutableStateOf(setOf<String>()) }

    val allProfiles = remember { DeviceCatalog.allProfiles }
    val brandCount = remember(allProfiles) { allProfiles.map { it.brand }.toSet().size }
    val filteredProfiles = remember(searchText, selectedCategory) {
        DeviceCatalog.search(searchText, selectedCategory)
    }
    val categoryCounts = remember(allProfiles) {
        DeviceCategory.entries.associateWith { cat -> allProfiles.count { it.category == cat } }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBack != null) 4.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = BayRideColors.Cyan
                    )
                }
            }
            Text(
                text = "Supported Devices",
                color = BayRideColors.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search box
            item {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Search brand, model, or protocol…",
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

            // Summary header with 4x2 category grid
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                BayRideColors.Cyan.copy(alpha = 0.32f),
                                                Color(0xFF2563EB).copy(alpha = 0.18f)
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sensors,
                                    contentDescription = null,
                                    tint = BayRideColors.Cyan,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${allProfiles.size} Supported Devices",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "$brandCount brands • ${DeviceCategory.entries.size} categories • BLE, ANT+ FE-C, Echelon, Di2/AXS, Radar, SmO2 & FIT",
                                    color = BayRideColors.TextSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }

                        DeviceCategory.entries.chunked(4).forEach { rowCategories ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowCategories.forEach { cat ->
                                    val isSelected = selectedCategory == cat
                                    val catColor = deviceCategoryColor(cat)
                                    val count = categoryCounts[cat] ?: 0
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                selectedCategory = if (isSelected) null else cat
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSelected) catColor else Color.White.copy(alpha = 0.06f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) catColor else Color.White.copy(alpha = 0.08f)
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = deviceCategoryIcon(cat),
                                                contentDescription = null,
                                                tint = if (isSelected) Color.Black else catColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "$count",
                                                color = if (isSelected) Color.Black else Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                            Text(
                                                text = cat.shortName,
                                                color = if (isSelected) Color.Black.copy(alpha = 0.8f) else BayRideColors.TextSecondary,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Horizontal filter chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CatalogChip(
                        title = "All",
                        count = allProfiles.size,
                        icon = null,
                        isSelected = selectedCategory == null,
                        color = BayRideColors.Cyan,
                        onClick = { selectedCategory = null }
                    )
                    DeviceCategory.entries.forEach { cat ->
                        CatalogChip(
                            title = cat.displayName,
                            count = categoryCounts[cat] ?: 0,
                            icon = deviceCategoryIcon(cat),
                            isSelected = selectedCategory == cat,
                            color = deviceCategoryColor(cat),
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat }
                        )
                    }
                }
            }

            // Count header & clear button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (selectedCategory == null && searchText.isBlank()) {
                            "ALL ${filteredProfiles.size} SUPPORTED DEVICES"
                        } else {
                            "SHOWING ${filteredProfiles.size} OF ${allProfiles.size} DEVICES"
                        },
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    if (selectedCategory != null || searchText.isNotEmpty()) {
                        Text(
                            text = "Clear",
                            color = BayRideColors.Cyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    selectedCategory = null
                                    searchText = ""
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (filteredProfiles.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.04f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = BayRideColors.TextSecondary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No matching devices",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Try searching by brand (Garmin Tacx, Wahoo, Polar), model, or protocol (FTMS, FE-C, Echelon, SmO2, Radar).",
                                color = BayRideColors.TextSecondary,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(filteredProfiles, key = { it.id }) { profile ->
                    val isExpanded = expandedIds.contains(profile.id)
                    DeviceProfileCard(
                        profile = profile,
                        isExpanded = isExpanded,
                        onToggleExpand = {
                            expandedIds = if (isExpanded) expandedIds - profile.id else expandedIds + profile.id
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun CatalogChip(
    title: String,
    count: Int,
    icon: ImageVector?,
    isSelected: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (isSelected) color else Color.White.copy(alpha = 0.08f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) Color.Black else Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = title,
                color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isSelected) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "$count",
                    color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceProfileCard(
    profile: DeviceProfile,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val accent = deviceCategoryColor(profile.category)
    val caps = remember(profile.id) { buildCapabilityLabels(profile) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggleExpand),
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = if (isExpanded) 0.08f else 0.05f),
        border = BorderStroke(
            1.dp,
            if (isExpanded) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = deviceCategoryIcon(profile.category),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = profile.brand.uppercase(Locale.US),
                            color = accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(text = "•", color = BayRideColors.TextSecondary, fontSize = 10.sp)
                        Text(
                            text = profile.category.shortName,
                            color = BayRideColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = profile.modelName,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = BayRideColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                profile.supportedProtocols.forEach { proto ->
                    ProtocolBadge(protocolKind = proto, compact = true)
                }
            }

            if (caps.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    caps.forEach { label ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = label,
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Text(
                text = profile.pairingNotes,
                color = BayRideColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = BayRideColors.TextSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "FIT Mfg ID: ${profile.fitManufacturerID}",
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        profile.fitProductID?.let { prodId ->
                            Text(
                                text = "Product: $prodId",
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (profile.nameMatchPatterns.isNotEmpty()) {
                        Text(
                            text = "Auto-match: ${profile.nameMatchPatterns.joinToString(", ")}",
                            color = BayRideColors.TextSecondary.copy(alpha = 0.85f),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

private fun buildCapabilityLabels(profile: DeviceProfile): List<String> {
    val c = profile.capabilities
    val tags = mutableListOf<String>()
    if (c.supportsTilt) {
        val minG = c.minGradePercent.roundToInt()
        val maxG = c.maxGradePercent.roundToInt()
        tags.add("Tilt $minG/+$maxG%")
    }
    if (c.supportsRoadFeel) tags.add("Road Feel")
    if (c.supportsDownhillDrive) tags.add("Downhill")
    if (c.supportsERG) tags.add("ERG")
    if (c.supportsSIM) tags.add("SIM")
    if (c.supportsLeftRightBalance) tags.add("L/R Bal")
    if (c.supportsHRV) tags.add("HRV")
    if (c.supportsCalibration) tags.add("Calibrate")
    if (c.supportsFanControl) tags.add("Fan")
    if (c.supportsSteering) tags.add("Steer")
    if (c.supportsVirtualShifting) tags.add("Shift")
    if (c.supportsElectronicShifting) tags.add("e-Shift")
    if (c.supportsRadar) tags.add("Radar")
    if (c.supportsMuscleOxygen) tags.add("SmO2")
    if (c.supportsTirePressure) tags.add("TPMS")
    if (c.supportsTemperature) tags.add("Temp")
    if (c.supportsBridgeBroadcast) tags.add("Bridge")
    if (!c.supportsERG && !c.supportsSIM && c.supportsResistanceLevel) tags.add("Resist")
    if (c.supportsPower && c.maxPowerWatts > 0 &&
        (profile.category == DeviceCategory.smartBike || profile.category == DeviceCategory.smartTrainer)
    ) {
        tags.add("${c.maxPowerWatts}W max")
    }
    return tags
}
