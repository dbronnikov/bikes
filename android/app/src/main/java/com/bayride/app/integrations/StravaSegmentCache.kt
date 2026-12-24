package com.bayride.app.integrations

import android.content.Context
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Disk-backed JSON cache for Strava API responses enforcing a strict **7-day TTL**.
 * Expired entries are evicted on load and on read. Call [clearAll] on Strava disconnect.
 */
class StravaSegmentCache(
    private val cacheDir: File,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val ttlMillis: Long = SEVEN_DAYS_MILLIS
) {
    constructor(context: Context) : this(
        cacheDir = File(context.applicationContext.cacheDir, CACHE_FOLDER_NAME)
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    init {
        cacheDir.mkdirs()
        purgeExpired()
    }

    val entryCount: Int
        get() = synchronized(lock) {
            purgeExpiredLocked()
            cacheDir.listFiles { f -> f.isFile && f.extension == "json" }?.size ?: 0
        }

    fun <T> get(key: String, serializer: KSerializer<T>): T? = synchronized(lock) {
        val file = fileForKey(key)
        if (!file.isFile) return null
        val envelope = runCatching {
            json.decodeFromString<CacheEnvelope>(file.readText(Charsets.UTF_8))
        }.getOrElse {
            file.delete()
            return null
        }
        val age = clockMillis() - envelope.cachedAtMillis
        if (age < 0L || age > ttlMillis) {
            file.delete()
            return null
        }
        return runCatching { json.decodeFromString(serializer, envelope.payloadJson) }.getOrElse {
            file.delete()
            null
        }
    }

    fun <T> put(key: String, value: T, serializer: KSerializer<T>) = synchronized(lock) {
        cacheDir.mkdirs()
        val payload = json.encodeToString(serializer, value)
        val envelope = CacheEnvelope(
            key = key,
            cachedAtMillis = clockMillis(),
            payloadJson = payload
        )
        val raw = json.encodeToString(CacheEnvelope.serializer(), envelope)
        val target = fileForKey(key)
        val tmp = File(cacheDir, "${target.name}.tmp")
        runCatching {
            tmp.writeText(raw, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(raw, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun remove(key: String) = synchronized(lock) {
        fileForKey(key).delete()
    }

    fun purgeExpired() = synchronized(lock) {
        purgeExpiredLocked()
    }

    fun clearAll() = synchronized(lock) {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun purgeExpiredLocked() {
        val now = clockMillis()
        val files = cacheDir.listFiles { f -> f.isFile && f.extension == "json" } ?: return
        for (file in files) {
            val envelope = runCatching {
                json.decodeFromString<CacheEnvelope>(file.readText(Charsets.UTF_8))
            }.getOrNull()
            if (envelope == null || (now - envelope.cachedAtMillis) > ttlMillis || (now - envelope.cachedAtMillis) < 0L) {
                file.delete()
            }
        }
    }

    private fun fileForKey(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$digest.json")
    }

    @Serializable
    private data class CacheEnvelope(
        val key: String,
        val cachedAtMillis: Long,
        val payloadJson: String
    )

    companion object {
        const val CACHE_FOLDER_NAME = "strava_segment_cache"
        const val SEVEN_DAYS_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L
    }
}
