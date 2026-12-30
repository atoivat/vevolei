package com.vevolei.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import kotlinx.coroutines.flow.first

private val Context.veVoleiDataStore: DataStore<Preferences> by preferencesDataStore(name = "vevolei_prefs")

data class PersistedSnapshot(
    val red: Int = 0,
    val blue: Int = 0,
    val sidesSwapped: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.STANDARD,
    val neonMaxBrightness: Boolean = true,
    val audioEnabled: Boolean = false,
    val clipDurationSec: Int = ScoreboardState.DEFAULT_CLIP_DURATION_SEC,
)

class ScoreboardPreferences(private val context: Context) {

    suspend fun load(): PersistedSnapshot {
        val prefs = context.veVoleiDataStore.data.first()
        val modeRaw = prefs[KEY_DISPLAY_MODE] ?: DisplayMode.STANDARD.name
        val mode = runCatching { DisplayMode.valueOf(modeRaw) }.getOrDefault(DisplayMode.STANDARD)
        val duration = (prefs[KEY_CLIP_DURATION] ?: ScoreboardState.DEFAULT_CLIP_DURATION_SEC)
            .let { if (it in ScoreboardState.ALLOWED_CLIP_DURATIONS) it else ScoreboardState.DEFAULT_CLIP_DURATION_SEC }
        return PersistedSnapshot(
            red = (prefs[KEY_RED] ?: 0).coerceIn(ScoreboardState.MIN_SCORE, ScoreboardState.MAX_SCORE),
            blue = (prefs[KEY_BLUE] ?: 0).coerceIn(ScoreboardState.MIN_SCORE, ScoreboardState.MAX_SCORE),
            sidesSwapped = prefs[KEY_SIDES_SWAPPED] ?: false,
            displayMode = mode,
            neonMaxBrightness = prefs[KEY_NEON_MAX_BRIGHTNESS] ?: true,
            audioEnabled = prefs[KEY_AUDIO_ENABLED] ?: false,
            clipDurationSec = duration,
        )
    }

    suspend fun save(state: ScoreboardState) {
        context.veVoleiDataStore.edit { prefs ->
            prefs[KEY_RED] = state.red
            prefs[KEY_BLUE] = state.blue
            prefs[KEY_SIDES_SWAPPED] = state.sidesSwapped
            prefs[KEY_DISPLAY_MODE] = state.displayMode.name
            prefs[KEY_NEON_MAX_BRIGHTNESS] = state.neonMaxBrightness
            prefs[KEY_AUDIO_ENABLED] = state.audioEnabled
            prefs[KEY_CLIP_DURATION] = state.clipDurationSec
        }
    }

    private companion object {
        val KEY_RED = intPreferencesKey("score_red")
        val KEY_BLUE = intPreferencesKey("score_blue")
        val KEY_SIDES_SWAPPED = booleanPreferencesKey("sides_swapped")
        val KEY_DISPLAY_MODE = stringPreferencesKey("display_mode")
        val KEY_NEON_MAX_BRIGHTNESS = booleanPreferencesKey("neon_max_brightness")
        val KEY_AUDIO_ENABLED = booleanPreferencesKey("audio_enabled")
        val KEY_CLIP_DURATION = intPreferencesKey("clip_duration_sec")
    }
}
