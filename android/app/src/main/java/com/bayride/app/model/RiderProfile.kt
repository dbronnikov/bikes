package com.bayride.app.model

import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
enum class UnitSystem(val displayName: String) {
    @SerialName("imperial")
    imperial("Imperial (mi, ft, mph)"),

    @SerialName("metric")
    metric("Metric (km, m, km/h)")
}

@Serializable
data class RiderProfile(
    val riderWeightKg: Double = 75.0,
    val bikeWeightKg: Double = 8.5,
    val ftpWatts: Int = 250,
    val maxHeartRate: Int = 185,
    val trainerDifficulty: Double = 1.0,
    val downhillGradeScale: Double = 0.5,
    val unitSystem: UnitSystem = UnitSystem.imperial,
    val autoSaveHealth: Boolean = true,
    val attachVirtualRouteToHealth: Boolean = true,
    val autoUploadStrava: Boolean = false,
    val stravaSportType: String = "VirtualRide",
    val powerSmoothing3s: Boolean = true,
    val cda: Double = 0.32,
    val preferredCockpitMode: CockpitViewMode = CockpitViewMode.World3D,
    val preferredWorldCamera: WorldCameraPreset = WorldCameraPreset.RoadPOV,
    val preferredAtmosphere: WorldAtmosphere? = null,
    val showVirtualPacer: Boolean = true,
    val showMiniMapPiP: Boolean = true,
    val wheelCircumferenceMM: Int = 2105,
    val classicTrainerCurveId: String = "generic_fluid",
    val preferPowerMeterSource: Boolean = true,
    val enableBikeComputerBridge: Boolean = false,
    val headwindMode: HeadwindControlMode = HeadwindControlMode.heartRate,
    val simulatorPresetId: String = "wahoo_kickr_bike_pro",
    val roadFeelEnabled: Boolean = true,
    val roadFeelIntensity: Double = 0.75
) {
    val totalMassKg: Double
        get() = max(35.0, riderWeightKg + bikeWeightKg)

    val speedUnitLabel: String
        get() = if (unitSystem == UnitSystem.imperial) "mph" else "km/h"

    val distanceUnitLabel: String
        get() = if (unitSystem == UnitSystem.imperial) "mi" else "km"

    val elevationUnitLabel: String
        get() = if (unitSystem == UnitSystem.imperial) "ft" else "m"

    fun speedValue(fromMPS: Double): Double =
        if (unitSystem == UnitSystem.imperial) fromMPS * 2.236936 else fromMPS * 3.6

    fun formatSpeed(mps: Double, includeUnit: Boolean = false): String {
        val value = speedValue(max(0.0, mps))
        val formatted = String.format(Locale.US, "%.1f", value)
        return if (includeUnit) "$formatted $speedUnitLabel" else formatted
    }

    fun formatDistance(meters: Double, includeUnit: Boolean = true, decimals: Int = 2): String {
        val value = if (unitSystem == UnitSystem.imperial) meters / 1609.344 else meters / 1000.0
        val formatted = String.format(Locale.US, "%.${decimals}f", max(0.0, value))
        return if (includeUnit) "$formatted $distanceUnitLabel" else formatted
    }

    fun formatElevation(meters: Double, includeUnit: Boolean = true): String {
        val value = if (unitSystem == UnitSystem.imperial) meters * 3.28084 else meters
        val rounded = value.roundToInt()
        val num = NumberFormat.getIntegerInstance(Locale.US).format(rounded)
        return if (includeUnit) "$num $elevationUnitLabel" else num
    }

    fun formatWeightKg(kg: Double): String =
        if (unitSystem == UnitSystem.imperial) {
            String.format(Locale.US, "%.1f lb", kg * 2.20462)
        } else {
            String.format(Locale.US, "%.1f kg", kg)
        }

    fun formatWkg(watts: Double): String {
        if (riderWeightKg <= 0.0) return "0.0"
        return String.format(Locale.US, "%.2f", watts / riderWeightKg)
    }
}
