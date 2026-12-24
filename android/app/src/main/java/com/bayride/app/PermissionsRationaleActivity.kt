package com.bayride.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bayride.app.ui.theme.BayRideColors
import com.bayride.app.ui.theme.BayRideTheme

class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BayRideTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BayRideColors.BackgroundBrush)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "BayRide & Health Connect",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = BayRideColors.Cyan
                    )
                    Text(
                        text = "BayRide uses Health Connect to save your indoor cycling workouts, including power, speed, distance, heart rate, elevation gain, calories burned, and the virtual Bay Area route you rode.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = BayRideColors.TextPrimary
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BayRideColors.CardBg, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "How your data is used",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = BayRideColors.TextPrimary
                        )
                        Text(
                            text = "• Write completed cycling sessions, power, speed, distance, heart rate, elevation gain, calories, and optional virtual GPS routes.\n• Read your latest FTP (power) and workout records so BayRide can tailor structured ERG intervals.\n• Your health data stays on your device in Health Connect and is never sold or shared with advertisers.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BayRideColors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { finish() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BayRideColors.Cyan,
                            contentColor = BayRideColors.BgTop
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
