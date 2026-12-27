package com.tungsahur.keyboard.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import com.tungsahur.keyboard.R
import com.tungsahur.keyboard.data.TungPrefs
import java.io.File
import kotlin.random.Random

data class PlayResult(
    val played: Boolean,
    val isComboTriggered: Boolean,
    val comboCount: Int
)

class TungSoundEngine(
    private val context: Context,
    private val prefs: TungPrefs
) {
    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(audioAttributes)
        .build()

    private val loadedIds = mutableSetOf<Int>()

    private val classicSoundId: Int
    private val deepSoundId: Int
    private val comboSoundId: Int
    private val backspaceSoundId: Int

    @Volatile
    private var customSoundId: Int = 0

    @Volatile
    private var customSoundLoaded: Boolean = false

    @Volatile
    private var useMediaPlayerForCustom: Boolean = false

    @Volatile
    private var isReleased: Boolean = false

    @Volatile
    private var lastStreamId: Int = 0

    private var fallbackMediaPlayer: MediaPlayer? = null
    private val mediaPlayerLock = Any()

    private var comboCount: Int = 0
    private var lastTapTimeMs: Long = 0L

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (isReleased) return@setOnLoadCompleteListener
            synchronized(loadedIds) {
                if (status == 0) {
                    loadedIds.add(sampleId)
                }
            }
            if (sampleId == customSoundId && customSoundId != 0) {
                if (status == 0) {
                    customSoundLoaded = true
                    useMediaPlayerForCustom = false
                } else {
                    customSoundLoaded = false
                    useMediaPlayerForCustom = true
                }
            }
        }

        classicSoundId = soundPool.load(context, R.raw.tung_hit, 1)
        deepSoundId = soundPool.load(context, R.raw.tung_deep, 1)
        comboSoundId = soundPool.load(context, R.raw.tung_combo, 1)
        backspaceSoundId = soundPool.load(context, R.raw.tung_backspace, 1)

        reloadCustomSound()
    }

    fun playKeyTap(isSpecialKey: Boolean = false, isBackspace: Boolean = false): PlayResult {
        if (isReleased) {
            return PlayResult(played = false, isComboTriggered = false, comboCount = 0)
        }

        val now = SystemClock.elapsedRealtime()
        val isComboTriggered: Boolean

        if (isBackspace) {
            isComboTriggered = false
        } else {
            if (now - lastTapTimeMs > COMBO_RESET_MS) {
                comboCount = 1
            } else {
                comboCount += 1
            }
            lastTapTimeMs = now

            val interval = prefs.comboInterval.coerceAtLeast(1)
            isComboTriggered = prefs.comboEnabled && (comboCount % interval == 0)
        }

        val volume = prefs.volume.coerceIn(0.0f, 1.0f)
        if (prefs.isMuted || volume <= 0.0f) {
            return PlayResult(
                played = false,
                isComboTriggered = isComboTriggered,
                comboCount = comboCount
            )
        }

        val played = when {
            isBackspace -> {
                if (prefs.soundMode == TungPrefs.SoundMode.CUSTOM && hasValidCustomFile()) {
                    playCustomSound(volume * 0.85f, accentPitch = 1.12f)
                } else {
                    playPoolSound(classicSoundId, volume * 0.85f, computePitch(base = 1.12f))
                }
            }
            isComboTriggered -> {
                if (prefs.soundMode == TungPrefs.SoundMode.CUSTOM && hasValidCustomFile()) {
                    playCustomSound(volume, accentPitch = 1.10f)
                } else {
                    playPoolSound(comboSoundId, volume, computePitch(base = 1.0f, spread = 0.04f))
                }
            }
            isSpecialKey -> {
                when (prefs.soundMode) {
                    TungPrefs.SoundMode.CLASSIC -> playPoolSound(
                        classicSoundId,
                        volume,
                        computePitch(base = 0.94f)
                    )
                    TungPrefs.SoundMode.DEEP -> playPoolSound(
                        deepSoundId,
                        volume,
                        computePitch(base = 0.92f)
                    )
                    TungPrefs.SoundMode.COMBO -> playPoolSound(
                        comboSoundId,
                        volume,
                        computePitch(base = 1.0f, spread = 0.04f)
                    )
                    TungPrefs.SoundMode.CUSTOM -> {
                        if (hasValidCustomFile()) {
                            playCustomSound(volume, accentPitch = 0.96f)
                        } else {
                            playPoolSound(classicSoundId, volume, computePitch(base = 0.94f))
                        }
                    }
                }
            }
            else -> {
                playForCurrentMode(volume)
            }
        }

        return PlayResult(
            played = played,
            isComboTriggered = isComboTriggered,
            comboCount = comboCount
        )
    }

    fun playComboBurst() {
        if (isReleased) return
        val volume = prefs.volume.coerceIn(0.0f, 1.0f)
        if (prefs.isMuted || volume <= 0.0f) return
        playPoolSound(comboSoundId, volume, computePitch(base = 1.0f, spread = 0.03f))
    }

    fun reloadCustomSound() {
        if (isReleased) return

        val previousId = customSoundId
        customSoundId = 0
        customSoundLoaded = false
        useMediaPlayerForCustom = false

        if (previousId != 0) {
            synchronized(loadedIds) {
                loadedIds.remove(previousId)
            }
            try {
                soundPool.unload(previousId)
            } catch (_: Exception) {
                // Ignore unload error if already released
            }
        }

        val path = prefs.customAudioPath ?: return
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return
        }

        if (file.length() > MAX_SOUNDPOOL_FILE_BYTES) {
            useMediaPlayerForCustom = true
            return
        }

        try {
            val id = soundPool.load(path, 1)
            if (id != 0) {
                customSoundId = id
            } else {
                useMediaPlayerForCustom = true
            }
        } catch (_: Exception) {
            useMediaPlayerForCustom = true
        }
    }

    fun testCurrentSound() {
        if (isReleased) return
        val vol = prefs.volume.coerceIn(0.0f, 1.0f).let { if (it <= 0.0f) 0.7f else it }
        playForCurrentMode(vol)
    }

    fun release() {
        if (isReleased) return
        isReleased = true

        synchronized(mediaPlayerLock) {
            releaseFallbackMediaPlayerLocked()
        }
        synchronized(loadedIds) {
            loadedIds.clear()
        }
        try {
            soundPool.release()
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun playForCurrentMode(volume: Float): Boolean {
        return when (prefs.soundMode) {
            TungPrefs.SoundMode.CLASSIC -> {
                playPoolSound(classicSoundId, volume, computePitch())
            }
            TungPrefs.SoundMode.DEEP -> {
                playPoolSound(deepSoundId, volume, computePitch())
            }
            TungPrefs.SoundMode.COMBO -> {
                playPoolSound(comboSoundId, volume, computePitch(spread = 0.04f))
            }
            TungPrefs.SoundMode.CUSTOM -> {
                if (hasValidCustomFile()) {
                    playCustomSound(volume, accentPitch = 1.0f)
                } else {
                    playPoolSound(classicSoundId, volume, computePitch())
                }
            }
        }
    }

    private fun playCustomSound(volume: Float, accentPitch: Float): Boolean {
        val id = customSoundId
        if (!useMediaPlayerForCustom && id != 0 && customSoundLoaded) {
            val pitch = computePitch(base = accentPitch)
            if (playPoolSound(id, volume, pitch)) {
                return true
            }
        }
        val path = prefs.customAudioPath ?: return false
        return playWithMediaPlayerFallback(path, volume)
    }

    private fun playPoolSound(soundId: Int, volume: Float, rate: Float): Boolean {
        if (isReleased || soundId == 0) return false
        val clampedVol = volume.coerceIn(0.0f, 1.0f)
        val clampedRate = rate.coerceIn(0.5f, 2.0f)
        val prevStream = lastStreamId
        if (prevStream != 0) {
            try {
                soundPool.stop(prevStream)
            } catch (_: Exception) {
                // Ignore stop error
            }
        }
        val streamId = try {
            soundPool.play(soundId, clampedVol, clampedVol, 1, 0, clampedRate)
        } catch (_: Exception) {
            0
        }
        if (streamId != 0) {
            lastStreamId = streamId
        }
        return streamId != 0
    }

    private fun playWithMediaPlayerFallback(path: String, volume: Float): Boolean {
        val file = File(path)
        if (!file.exists() || !file.isFile) return false

        synchronized(mediaPlayerLock) {
            if (isReleased) return false
            releaseFallbackMediaPlayerLocked()
            return try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(audioAttributes)
                    setDataSource(path)
                    val v = volume.coerceIn(0.0f, 1.0f)
                    setVolume(v, v)
                    setOnPreparedListener { player ->
                        try {
                            player.start()
                        } catch (_: Exception) {
                            // Ignore
                        }
                    }
                    setOnCompletionListener { player ->
                        synchronized(mediaPlayerLock) {
                            if (fallbackMediaPlayer === player) {
                                fallbackMediaPlayer = null
                            }
                        }
                        try {
                            player.release()
                        } catch (_: Exception) {
                            // Ignore
                        }
                    }
                    setOnErrorListener { player, _, _ ->
                        synchronized(mediaPlayerLock) {
                            if (fallbackMediaPlayer === player) {
                                fallbackMediaPlayer = null
                            }
                        }
                        try {
                            player.release()
                        } catch (_: Exception) {
                            // Ignore
                        }
                        true
                    }
                    prepareAsync()
                }
                fallbackMediaPlayer = mp
                true
            } catch (_: Exception) {
                releaseFallbackMediaPlayerLocked()
                false
            }
        }
    }

    private fun releaseFallbackMediaPlayerLocked() {
        val mp = fallbackMediaPlayer ?: return
        fallbackMediaPlayer = null
        try {
            if (mp.isPlaying) {
                mp.stop()
            }
        } catch (_: Exception) {
            // Ignore
        }
        try {
            mp.release()
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun hasValidCustomFile(): Boolean {
        val path = prefs.customAudioPath ?: return false
        val f = File(path)
        return f.exists() && f.isFile && f.length() > 0L
    }

    private fun computePitch(base: Float = 1.0f, spread: Float = PITCH_SPREAD): Float {
        if (!prefs.pitchVariation) return base.coerceIn(0.5f, 2.0f)
        val delta = (Random.nextFloat() * 2.0f - 1.0f) * spread
        return (base + delta).coerceIn(0.5f, 2.0f)
    }

    companion object {
        private const val MAX_STREAMS = 8
        private const val COMBO_RESET_MS = 1200L
        private const val PITCH_SPREAD = 0.06f
        private const val MAX_SOUNDPOOL_FILE_BYTES = 800L * 1024L
    }
}
