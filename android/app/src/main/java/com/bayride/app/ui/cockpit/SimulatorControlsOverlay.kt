package com.bayride.app.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.contracts.SimulatorUiState
import com.bayride.app.ui.theme.BayRideColors
import kotlin.math.roundToInt

@Composable
fun SimulatorControlsOverlay(
    simulatorState: SimulatorUiState,
    onPowerChange: (Double) -> Unit,
    onCadenceChange: (Double) -> Unit,
    onPreset: (watts: Double, cadence: Double) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(16.dp)
    val powerWatts = simulatorState.targetSimulatedPowerWatts.roundToInt()
    val cadenceRpm = simulatorState.targetSimulatedCadenceRPM.roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color.Black.copy(alpha = 0.84f))
            .border(1.dp, BayRideColors.Cyan.copy(alpha = 0.45f), cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = BayRideColors.Cyan,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "  VIRTUAL BIKE SIMULATOR",
                color = BayRideColors.Cyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close simulator",
                    tint = BayRideColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Power: $powerWatts W",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Slider(
                    value = simulatorState.targetSimulatedPowerWatts.toFloat().coerceIn(0f, 600f),
                    onValueChange = { raw ->
                        val stepped = ((raw / 5f).roundToInt() * 5).coerceIn(0, 600)
                        onPowerChange(stepped.toDouble())
                    },
                    valueRange = 0f..600f,
                    steps = 119,
                    colors = SliderDefaults.colors(
                        thumbColor = BayRideColors.Cyan,
                        activeTrackColor = BayRideColors.Cyan,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent
                    )
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Cadence: $cadenceRpm rpm",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Slider(
                    value = simulatorState.targetSimulatedCadenceRPM.toFloat().coerceIn(45f, 120f),
                    onValueChange = { raw ->
                        onCadenceChange(raw.roundToInt().coerceIn(45, 120).toDouble())
                    },
                    valueRange = 45f..120f,
                    colors = SliderDefaults.colors(
                        thumbColor = BayRideColors.Green,
                        activeTrackColor = BayRideColors.Green,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    )
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SimPresetButton("Coast", "0W", Color(0xFF94A3B8), Modifier.weight(1f)) {
                onPreset(0.0, 0.0)
            }
            SimPresetButton("Z2", "180W", Color(0xFF29ADFF), Modifier.weight(1f)) {
                onPreset(180.0, 85.0)
            }
            SimPresetButton("Tempo", "240W", BayRideColors.Green, Modifier.weight(1f)) {
                onPreset(240.0, 88.0)
            }
            SimPresetButton("Thresh", "290W", Color(0xFFFFC729), Modifier.weight(1f)) {
                onPreset(290.0, 90.0)
            }
            SimPresetButton("Sprint", "450W", BayRideColors.Red, Modifier.weight(1f)) {
                onPreset(450.0, 102.0)
            }
        }
    }
}

@Composable
private fun SimPresetButton(
    label: String,
    wattsLabel: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.22f))
            .border(1.dp, color.copy(alpha = 0.50f), shape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = wattsLabel,
            color = Color.White.copy(alpha = 0.82f),
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false
        )
    }
}
