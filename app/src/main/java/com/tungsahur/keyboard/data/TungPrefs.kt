package com.tungsahur.keyboard.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build

class TungPrefs(context: Context) {

    enum class SoundMode(val key: String) {
        CLASSIC("classic"),
        DEEP("deep"),
        COMBO("combo"),
        CUSTOM("custom");

        companion object {
            fun fromKey(k: String?): SoundMode = entries.find { it.key == k } ?: CLASSIC
        }
    }

    enum class LayoutStyle(val key: String) {
        AUTO("auto"),
        SAMSUNG("samsung"),
        COMPACT("compact");

        companion object {
            fun fromKey(k: String?): LayoutStyle = entries.find { it.key == k } ?: AUTO
        }
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var soundMode: SoundMode
        get() = SoundMode.fromKey(prefs.getString(KEY_SOUND_MODE, SoundMode.CLASSIC.key))
        set(value) {
            prefs.edit().putString(KEY_SOUND_MODE, value.key).apply()
        }

    var volume: Float
        get() = prefs.getFloat(KEY_VOLUME, 1.0f).coerceIn(0.0f, 1.0f)
        set(value) {
            prefs.edit().putFloat(KEY_VOLUME, value.coerceIn(0.0f, 1.0f)).apply()
        }

    var pitchVariation: Boolean
        get() = prefs.getBoolean(KEY_PITCH_VARIATION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_PITCH_VARIATION, value).apply()
        }

    var comboEnabled: Boolean
        get() = prefs.getBoolean(KEY_COMBO_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_COMBO_ENABLED, value).apply()
        }

    var comboInterval: Int
        get() = prefs.getInt(KEY_COMBO_INTERVAL, 3).coerceIn(1, 20)
        set(value) {
            prefs.edit().putInt(KEY_COMBO_INTERVAL, value.coerceIn(1, 20)).apply()
        }

    var hapticEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTIC_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HAPTIC_ENABLED, value).apply()
        }

    var visualEffectsEnabled: Boolean
        get() = prefs.getBoolean(KEY_VISUAL_EFFECTS_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_VISUAL_EFFECTS_ENABLED, value).apply()
        }

    var isMuted: Boolean
        get() = prefs.getBoolean(KEY_IS_MUTED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_IS_MUTED, value).apply()
        }

    var customAudioPath: String?
        get() = prefs.getString(KEY_CUSTOM_AUDIO_PATH, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_AUDIO_PATH, value).apply()
        }

    var customAudioName: String?
        get() = prefs.getString(KEY_CUSTOM_AUDIO_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_AUDIO_NAME, value).apply()
        }

    var layoutStyle: LayoutStyle
        get() = LayoutStyle.fromKey(prefs.getString(KEY_LAYOUT_STYLE, LayoutStyle.AUTO.key))
        set(value) {
            prefs.edit().putString(KEY_LAYOUT_STYLE, value.key).apply()
        }

    fun resolveEffectiveStyle(): LayoutStyle {
        val current = layoutStyle
        if (current != LayoutStyle.AUTO) return current
        return if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            LayoutStyle.SAMSUNG
        } else {
            LayoutStyle.COMPACT
        }
    }

    var showNumberRow: Boolean
        get() = prefs.getBoolean(KEY_SHOW_NUMBER_ROW, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_NUMBER_ROW, value).apply()
        }

    var autoCapitalize: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CAPITALIZE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CAPITALIZE, value).apply()
        }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "tung_sahur_prefs"

        const val KEY_SOUND_MODE = "sound_mode"
        const val KEY_VOLUME = "volume"
        const val KEY_PITCH_VARIATION = "pitch_variation"
        const val KEY_COMBO_ENABLED = "combo_enabled"
        const val KEY_COMBO_INTERVAL = "combo_interval"
        const val KEY_HAPTIC_ENABLED = "haptic_enabled"
        const val KEY_VISUAL_EFFECTS_ENABLED = "visual_effects_enabled"
        const val KEY_IS_MUTED = "is_muted"
        const val KEY_CUSTOM_AUDIO_PATH = "custom_audio_path"
        const val KEY_CUSTOM_AUDIO_NAME = "custom_audio_name"
        const val KEY_LAYOUT_STYLE = "layout_style"
        const val KEY_SHOW_NUMBER_ROW = "show_number_row"
        const val KEY_AUTO_CAPITALIZE = "auto_capitalize"
    }
}
