package com.tungsahur.keyboard.ime

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.tungsahur.keyboard.MainActivity
import com.tungsahur.keyboard.audio.TungSoundEngine
import com.tungsahur.keyboard.data.TungPrefs

class TungKeyboardService : InputMethodService(), TungKeyboardView.KeyboardActionListener {

    private lateinit var prefs: TungPrefs
    private lateinit var soundEngine: TungSoundEngine
    private var keyboardView: TungKeyboardView? = null
    private var lastCustomAudioPath: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val preferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mainHandler.post {
                val currentCustomPath = prefs.customAudioPath
                if (currentCustomPath != lastCustomAudioPath) {
                    lastCustomAudioPath = currentCustomPath
                    soundEngine.reloadCustomSound()
                }
                keyboardView?.updateMuteState(prefs.isMuted)
            }
        }

    override fun onCreate() {
        super.onCreate()
        prefs = TungPrefs(this)
        lastCustomAudioPath = prefs.customAudioPath
        soundEngine = TungSoundEngine(this, prefs)
        prefs.registerListener(preferenceChangeListener)
    }

    override fun onCreateInputView(): View {
        val view = TungKeyboardView(this).apply {
            actionListener = this@TungKeyboardService
            updateMuteState(prefs.isMuted)
            currentInputEditorInfo?.let { info ->
                updateImeOptions(info.imeOptions)
            }
        }
        keyboardView = view
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val currentCustomPath = prefs.customAudioPath
        if (currentCustomPath != lastCustomAudioPath) {
            lastCustomAudioPath = currentCustomPath
            soundEngine.reloadCustomSound()
        }
        keyboardView?.updateMuteState(prefs.isMuted)
        keyboardView?.updateImeOptions(info?.imeOptions ?: EditorInfo.IME_NULL)
    }

    override fun onTextKey(text: String, isSpecialKey: Boolean) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)

        val result = soundEngine.playKeyTap(isSpecialKey = isSpecialKey, isBackspace = false)
        triggerHaptic(strong = result.isComboTriggered)
        keyboardView?.showHitFeedback(
            comboCount = result.comboCount,
            isComboTriggered = result.isComboTriggered,
            visualEffectsEnabled = prefs.visualEffectsEnabled
        )
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }

        val result = soundEngine.playKeyTap(isSpecialKey = false, isBackspace = true)
        triggerHaptic(strong = false)
        keyboardView?.showHitFeedback(
            comboCount = result.comboCount,
            isComboTriggered = result.isComboTriggered,
            visualEffectsEnabled = prefs.visualEffectsEnabled,
            isBackspace = true
        )
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val imeOptions = info?.imeOptions ?: 0
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0

        val handledAction = if (!noEnterAction && action in SUPPORTED_IME_ACTIONS) {
            ic.performEditorAction(action)
        } else {
            false
        }

        if (!handledAction) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }

        val result = soundEngine.playKeyTap(isSpecialKey = true, isBackspace = false)
        triggerHaptic(strong = result.isComboTriggered)
        keyboardView?.showHitFeedback(
            comboCount = result.comboCount,
            isComboTriggered = result.isComboTriggered,
            visualEffectsEnabled = prefs.visualEffectsEnabled
        )
    }

    override fun onSahurBurst() {
        soundEngine.playComboBurst()
        triggerHaptic(strong = true)
        keyboardView?.showSahurBurstFeedback(prefs.visualEffectsEnabled)
    }

    override fun onToggleMute(): Boolean {
        val newMuted = !prefs.isMuted
        prefs.isMuted = newMuted
        return newMuted
    }

    override fun onOpenSettings() {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            // Ignore if activity cannot be launched from current context
        }
    }

    private fun triggerHaptic(strong: Boolean) {
        if (!prefs.hapticEnabled) return
        try {
            val vibrator = resolveVibrator() ?: return
            if (!vibrator.hasVibrator()) return

            val durationMs = if (strong) 36L else 18L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitude = if (strong) 210 else 95
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {
            // Ignore hardware/permission quirks on specific OEM devices
        }
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    override fun onDestroy() {
        if (::prefs.isInitialized) {
            prefs.unregisterListener(preferenceChangeListener)
        }
        if (::soundEngine.isInitialized) {
            soundEngine.release()
        }
        keyboardView = null
        super.onDestroy()
    }

    companion object {
        private val SUPPORTED_IME_ACTIONS = setOf(
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE
        )
    }
}
