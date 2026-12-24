package com.bayride.app.integrations

import android.content.Context
import android.util.Log
import com.bayride.app.contracts.HistoryUiState
import com.bayride.app.contracts.RideHistoryRepository
import com.bayride.app.model.RideRecord
import com.bayride.app.model.TrailRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists ride history, custom GPX routes, and binary .FIT files under `filesDir/BayRide/`.
 * Mirrors iOS `RideHistoryStore.swift`.
 */
class RideHistoryStore(context: Context) : RideHistoryRepository {
    private val baseDir = File(context.applicationContext.filesDir, "BayRide")
    private val ridesFile = File(baseDir, "rides.json")
    private val customRoutesFile = File(baseDir, "custom_routes.json")
    private val fitDir = File(baseDir, "FIT")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _state = MutableStateFlow(HistoryUiState())
    override val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    init {
        fitDir.mkdirs()
        load()
    }

    override fun load() {
        val loadedRides = runCatching {
            if (ridesFile.exists()) {
                json.decodeFromString<List<RideRecord>>(ridesFile.readText(Charsets.UTF_8))
                    .sortedByDescending { it.startEpochMillis }
            } else {
                emptyList()
            }
        }.onFailure {
            Log.w(TAG, "Failed to load rides.json", it)
        }.getOrDefault(emptyList())

        val loadedRoutes = runCatching {
            if (customRoutesFile.exists()) {
                json.decodeFromString<List<TrailRoute>>(customRoutesFile.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }
        }.onFailure {
            Log.w(TAG, "Failed to load custom_routes.json", it)
        }.getOrDefault(emptyList())

        _state.value = HistoryUiState(rides = loadedRides, customRoutes = loadedRoutes)
    }

    override fun saveRide(ride: RideRecord): Pair<RideRecord, ByteArray> {
        fitDir.mkdirs()
        val encodedFit = FitFileEncoder.encode(ride)
        val fitName = "bayride-${ride.id}.fit"
        writeAtomically(File(fitDir, fitName), encodedFit)

        val stored = ride.copy(fitFileName = fitName)
        val current = _state.value.rides.toMutableList()
        val idx = current.indexOfFirst { it.id == stored.id }
        if (idx >= 0) {
            current[idx] = stored
        } else {
            current.add(0, stored)
        }
        current.sortByDescending { it.startEpochMillis }
        _state.value = _state.value.copy(rides = current)
        persistRides(current)
        return stored to encodedFit
    }

    override fun updateRide(ride: RideRecord) {
        val current = _state.value.rides.toMutableList()
        val idx = current.indexOfFirst { it.id == ride.id }
        if (idx >= 0) {
            current[idx] = ride
            _state.value = _state.value.copy(rides = current)
            persistRides(current)
        }
    }

    override fun deleteRide(id: String) {
        val current = _state.value.rides.toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx >= 0) {
            current[idx].fitFileName?.let { fileName ->
                runCatching { File(fitDir, fileName).delete() }
            }
            current.removeAt(idx)
            _state.value = _state.value.copy(rides = current)
            persistRides(current)
        }
    }

    override fun fitFile(forRide: RideRecord): File? {
        forRide.fitFileName?.let { fileName ->
            val existing = File(fitDir, fileName)
            if (existing.exists()) return existing
        }
        return runCatching {
            fitDir.mkdirs()
            val fitData = FitFileEncoder.encode(forRide)
            val fileName = "bayride-${forRide.id}.fit"
            val outFile = File(fitDir, fileName)
            writeAtomically(outFile, fitData)
            if (forRide.fitFileName != fileName) {
                updateRide(forRide.copy(fitFileName = fileName))
            }
            outFile
        }.onFailure {
            Log.w(TAG, "Failed to materialize FIT file for ride=${forRide.id}", it)
        }.getOrNull()
    }

    override fun fitData(forRide: RideRecord): ByteArray {
        val file = fitFile(forRide)
        if (file != null && file.exists()) {
            runCatching { return file.readBytes() }
        }
        return FitFileEncoder.encode(forRide)
    }

    override fun addCustomRoute(route: TrailRoute) {
        val updated = listOf(route) + _state.value.customRoutes
        _state.value = _state.value.copy(customRoutes = updated)
        persistCustomRoutes(updated)
    }

    override fun deleteCustomRoute(id: String) {
        val updated = _state.value.customRoutes.filterNot { it.id == id }
        _state.value = _state.value.copy(customRoutes = updated)
        persistCustomRoutes(updated)
    }

    private fun persistRides(rides: List<RideRecord>) {
        runCatching {
            baseDir.mkdirs()
            writeAtomically(ridesFile, json.encodeToString(rides).toByteArray(Charsets.UTF_8))
        }.onFailure {
            Log.w(TAG, "Failed to persist rides.json", it)
        }
    }

    private fun persistCustomRoutes(routes: List<TrailRoute>) {
        runCatching {
            baseDir.mkdirs()
            writeAtomically(customRoutesFile, json.encodeToString(routes).toByteArray(Charsets.UTF_8))
        }.onFailure {
            Log.w(TAG, "Failed to persist custom_routes.json", it)
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    companion object {
        private const val TAG = "RideHistoryStore"
    }
}
