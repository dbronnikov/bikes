package com.bayride.app.bluetooth

import com.bayride.app.contracts.BikeSimulatorClient
import com.bayride.app.contracts.SimulatorUiState
import com.bayride.app.model.TacxRoadSurfacePattern
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class SimulatorTelemetrySnapshot(
    val activePresetId: String,
    val powerWatts: Int,
    val cadenceRPM: Double,
    val heartRateBPM: Int,
    val commandedGradePercent: Double,
    val commandedCrr: Double,
    val ergTargetWatts: Int?,
    val leftRightBalancePercent: Double?,
    val virtualGear: Int?,
    val hrvRmssdMs: Double?,
    val batteryPercent: Int,
    val coreTempCelsius: Double?,
    val activeRoadSurfacePattern: TacxRoadSurfacePattern
)

/**
 * Built-in virtual cycling hardware simulator supporting 7 hardware presets
 * (including Wahoo KICKR BIKE PRO and Garmin Tacx NEO 2T Smart) so routes, 3D camera,
 * tilt graphics, Road Feel, L/R balance, virtual shifting, ERG workouts, Health Connect,
 * and Strava uploads can be tested anytime without physical hardware.
 */
class BikeSimulator : BikeSimulatorClient {
    companion object {
        val presets: List<SimulatorHardwarePreset> = SimulatorHardwarePreset.presets
    }

    private val _state = MutableStateFlow(SimulatorUiState())
    override val state: StateFlow<SimulatorUiState> = _state.asStateFlow()

    private val _activePresetId = MutableStateFlow("wahoo_kickr_bike_pro")
    val activePresetId: StateFlow<String> = _activePresetId.asStateFlow()

    private val _leftRightBalancePercent = MutableStateFlow<Double?>(null)
    val leftRightBalancePercent: StateFlow<Double?> = _leftRightBalancePercent.asStateFlow()

    private val _virtualGear = MutableStateFlow<Int?>(null)
    val virtualGear: StateFlow<Int?> = _virtualGear.asStateFlow()

    private val _hrvRmssdMs = MutableStateFlow<Double?>(null)
    val hrvRmssdMs: StateFlow<Double?> = _hrvRmssdMs.asStateFlow()

    private val _batteryPercent = MutableStateFlow(92)
    val batteryPercent: StateFlow<Int> = _batteryPercent.asStateFlow()

    private val _coreTempCelsius = MutableStateFlow<Double?>(null)
    val coreTempCelsius: StateFlow<Double?> = _coreTempCelsius.asStateFlow()

    private val _activeRoadSurfacePattern = MutableStateFlow(TacxRoadSurfacePattern.off)
    val activeRoadSurfacePattern: StateFlow<TacxRoadSurfacePattern> = _activeRoadSurfacePattern.asStateFlow()

    val activePreset: SimulatorHardwarePreset
        get() = presets.firstOrNull { it.id == _activePresetId.value } ?: presets.first()

    private var smoothedPower: Double = 0.0
    private var smoothedHR: Double = 68.0
    private var phase: Double = 0.0

    fun setActivePresetId(id: String) {
        val resolved = presets.firstOrNull { it.id == id } ?: return
        _activePresetId.value = resolved.id
        _leftRightBalancePercent.value = if (resolved.supportsLeftRightBalance) 50.0 else null
        _virtualGear.value = if (resolved.supportsVirtualShifting) 14 else null
        if (!resolved.supportsRoadFeel) {
            _activeRoadSurfacePattern.value = TacxRoadSurfacePattern.off
        }
    }

    override fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(isEnabled = enabled) }
    }

    override fun setTargetSimulatedPowerWatts(watts: Double) {
        _state.update { it.copy(targetSimulatedPowerWatts = watts) }
    }

    override fun setTargetSimulatedCadenceRPM(rpm: Double) {
        _state.update { it.copy(targetSimulatedCadenceRPM = rpm) }
    }

    override fun applyPreset(watts: Double, cadence: Double) {
        _state.update {
            it.copy(
                targetSimulatedPowerWatts = watts,
                targetSimulatedCadenceRPM = cadence
            )
        }
    }

    fun applyRoadSurface(pattern: TacxRoadSurfacePattern, intensityPercent: Int) {
        _activeRoadSurfacePattern.value = if (activePreset.supportsRoadFeel && intensityPercent > 0) {
            pattern
        } else {
            TacxRoadSurfacePattern.off
        }
    }

    override fun resetForRide() {
        smoothedPower = _state.value.targetSimulatedPowerWatts * 0.5
        smoothedHR = 82.0
        phase = 0.0
        val preset = activePreset
        _leftRightBalancePercent.value = if (preset.supportsLeftRightBalance) 50.0 else null
        _virtualGear.value = if (preset.supportsVirtualShifting) 14 else null
        _hrvRmssdMs.value = 42.0
        _coreTempCelsius.value = 37.2
        _activeRoadSurfacePattern.value = TacxRoadSurfacePattern.off
    }

    override fun applySimulationParameters(gradePercent: Double, crr: Double) {
        val preset = activePreset
        val clamped = gradePercent.coerceIn(preset.minGradePercent, preset.maxGradePercent)
        _state.update {
            it.copy(
                commandedGradePercent = clamped,
                commandedCrr = crr,
                ergTargetWatts = null
            )
        }
    }

    override fun applyERGTarget(watts: Int) {
        val clamped = watts.coerceIn(0, 2500)
        _state.update {
            it.copy(
                ergTargetWatts = clamped,
                commandedGradePercent = 0.0
            )
        }
    }

    override fun step(dt: Double, ftp: Int) {
        if (dt <= 0.0) return
        phase += dt

        val preset = activePreset
        val snapshot = _state.value
        val targetPower = snapshot.ergTargetWatts?.toDouble() ?: snapshot.targetSimulatedPowerWatts

        // Smooth power response with subtle +/-3W pedal-stroke realism
        val powerAlpha = min(1.0, dt / 1.2)
        smoothedPower += (targetPower - smoothedPower) * powerAlpha
        val powerJitter = if (targetPower > 10.0) {
            sin(phase * 3.1) * 2.5 + cos(phase * 7.3) * 1.2
        } else {
            0.0
        }
        val outPower = max(0, (smoothedPower + powerJitter).roundToInt())

        // Cadence follows target (coasts to 0 when target power is 0)
        val outCadence = if (targetPower <= 5.0) {
            0.0
        } else {
            val cadenceJitter = sin(phase * 1.9) * 1.2
            (snapshot.targetSimulatedCadenceRPM + cadenceJitter).coerceIn(30.0, 140.0)
        }

        // Physiological heart rate lag model (~15s time constant)
        val ftpSafe = max(100.0, ftp.toDouble())
        val intensity = min(1.25, outPower.toDouble() / ftpSafe)
        val targetHR = 62.0 + intensity * 108.0
        val hrAlpha = min(1.0, dt / 15.0)
        smoothedHR += (targetHR - smoothedHR) * hrAlpha
        val outHR = smoothedHR.roundToInt().coerceIn(48, 205)

        // HRV RMSSD inversely correlated with intensity
        _hrvRmssdMs.value = (56.0 - intensity * 36.0 + sin(phase * 0.4) * 2.0).coerceIn(8.0, 90.0)

        // Dual-sided L/R pedal balance when supported by preset
        _leftRightBalancePercent.value = if (preset.supportsLeftRightBalance) {
            if (targetPower > 5.0) 50.0 + sin(phase * 0.5) * 1.1 else 50.0
        } else {
            null
        }

        // Virtual gear shifting model (1..24) when supported by preset
        _virtualGear.value = if (preset.supportsVirtualShifting) {
            val gradeFactor = snapshot.commandedGradePercent * 0.55
            val powerFactor = (outPower.toDouble() - ftpSafe * 0.65) / 45.0
            (14.0 - gradeFactor + powerFactor).roundToInt().coerceIn(1, 24)
        } else {
            null
        }

        // Gentle core temperature rise with intensity
        _coreTempCelsius.value = min(39.2, 37.1 + intensity * 1.25 + sin(phase * 0.08) * 0.05)

        _state.update {
            it.copy(
                powerWatts = outPower,
                cadenceRPM = outCadence,
                heartRateBPM = outHR
            )
        }
    }

    fun currentSnapshot(): SimulatorTelemetrySnapshot {
        val s = _state.value
        return SimulatorTelemetrySnapshot(
            activePresetId = _activePresetId.value,
            powerWatts = s.powerWatts,
            cadenceRPM = s.cadenceRPM,
            heartRateBPM = s.heartRateBPM,
            commandedGradePercent = s.commandedGradePercent,
            commandedCrr = s.commandedCrr,
            ergTargetWatts = s.ergTargetWatts,
            leftRightBalancePercent = _leftRightBalancePercent.value,
            virtualGear = _virtualGear.value,
            hrvRmssdMs = _hrvRmssdMs.value,
            batteryPercent = _batteryPercent.value,
            coreTempCelsius = _coreTempCelsius.value,
            activeRoadSurfacePattern = _activeRoadSurfacePattern.value
        )
    }
}
