package com.metrolist.shared.playlistimport

import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object ImportManualMatchOverrides {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }
    private const val KEY_SEPARATOR = '|'

    private fun key(
        provider: String,
        trackKey: String,
    ): String = "$provider$KEY_SEPARATOR$trackKey"

    private fun load(): MutableMap<String, String> =
        runCatching {
            val raw = Settings.shared.importManualMatchOverrides
            if (raw.isBlank()) {
                mutableMapOf()
            } else {
                json.decodeFromString<Map<String, String>>(raw).toMutableMap()
            }
        }.getOrElse { mutableMapOf() }

    private fun save(values: Map<String, String>) {
        Settings.shared.importManualMatchOverrides = json.encodeToString(values)
    }

    fun getSongId(
        provider: String,
        trackKey: String,
    ): String? = synchronized(lock) { load()[key(provider, trackKey)] }

    fun overridesForProvider(provider: String): Map<String, String> =
        synchronized(lock) {
            val prefix = "$provider$KEY_SEPARATOR"
            load()
                .filterKeys { it.startsWith(prefix) }
                .mapKeys { (key, _) -> key.removePrefix(prefix) }
        }

    fun setOverride(
        provider: String,
        trackKey: String,
        songId: String,
    ) {
        synchronized(lock) {
            val values = load()
            values[key(provider, trackKey)] = songId
            save(values)
        }
    }

    fun removeOverride(
        provider: String,
        trackKey: String,
    ) {
        synchronized(lock) {
            val values = load()
            if (values.remove(key(provider, trackKey)) != null) {
                save(values)
            }
        }
    }

    fun hasOverride(
        provider: String,
        trackKey: String,
    ): Boolean = synchronized(lock) { key(provider, trackKey) in load() }

    fun clearAll() {
        synchronized(lock) { save(emptyMap()) }
    }
}
