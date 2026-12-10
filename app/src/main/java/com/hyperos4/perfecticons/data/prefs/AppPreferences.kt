package com.hyperos4.perfecticons.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.LocalCacheIndex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

private val Context.dataStore by preferencesDataStore(name = "hyperos4_perfect_icons_prefs")

class AppPreferences(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val configKey = stringPreferencesKey("build_config_json")

    private val cacheIndexFile: File
        get() = File(context.filesDir, "cache_index.json")

    val configFlow: Flow<BuildConfigState> = context.dataStore.data.map { prefs ->
        prefs[configKey]?.let { raw ->
            runCatching { json.decodeFromString<BuildConfigState>(raw) }.getOrNull()
        } ?: BuildConfigState()
    }

    suspend fun getConfig(): BuildConfigState = configFlow.first()

    suspend fun updateConfig(transform: (BuildConfigState) -> BuildConfigState) {
        context.dataStore.edit { prefs ->
            val current = prefs[configKey]?.let {
                runCatching { json.decodeFromString<BuildConfigState>(it) }.getOrNull()
            } ?: BuildConfigState()
            prefs[configKey] = json.encodeToString(transform(current))
        }
    }

    fun loadCacheIndex(): LocalCacheIndex {
        if (!cacheIndexFile.exists()) return LocalCacheIndex()
        return runCatching {
            json.decodeFromString<LocalCacheIndex>(cacheIndexFile.readText(Charsets.UTF_8))
        }.getOrDefault(LocalCacheIndex())
    }

    fun saveCacheIndex(index: LocalCacheIndex) {
        cacheIndexFile.writeText(json.encodeToString(index), Charsets.UTF_8)
    }

    fun clearIconCache(cacheRootDir: File): Long {
        val repoDir = File(cacheRootDir, "repo_files")
        val freed = repoDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        repoDir.deleteRecursively()
        cacheIndexFile.delete()
        return freed
    }

    fun calculateCacheSizeBytes(cacheRootDir: File): Long {
        val repoDir = File(cacheRootDir, "repo_files")
        if (!repoDir.exists()) return 0L
        return repoDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
