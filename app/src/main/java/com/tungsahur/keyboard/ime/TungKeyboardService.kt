package com.tungsahur.keyboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.tungsahur.keyboard.MainActivity
import com.tungsahur.keyboard.audio.TungSoundEngine
import com.tungsahur.keyboard.data.TungPrefs
import kotlin.math.abs

class TungKeyboardService : InputMethodService(), TungKeyboardView.KeyboardActionListener {

    private lateinit var prefs: TungPrefs
    private lateinit var soundEngine: TungSoundEngine
    private var keyboardView: TungKeyboardView? = null
    private var lastCustomAudioPath: String? = null
    private var lastSpaceTapTime: Long = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    private val preferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mainHandler.post {
                val currentCustomPath = prefs.customAudioPath
                if (currentCustomPath != lastCustomAudioPath) {
                    lastCustomAudioPath = currentCustomPath
                    soundEngine.reloadCustomSound()
                }
                keyboardView?.applyConfig(
                    effectiveStyle = prefs.resolveEffectiveStyle(),
                    showNumberRow = prefs.showNumberRow,
                    isMuted = prefs.isMuted
                )
            }
        }

    override fun onCreate() {
        super.onCreate()
        prefs = TungPrefs(this)
        lastCustomAudioPath = prefs.customAudioPath
        soundEngine = TungSoundEngine(this, prefs)
        prefs.registerListener(preferenceChangeListener)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val view = TungKeyboardView(this).apply {
            actionListener = this@TungKeyboardService
            applyConfig(
                effectiveStyle = prefs.resolveEffectiveStyle(),
                showNumberRow = prefs.showNumberRow,
                isMuted = prefs.isMuted
            )
            currentInputEditorInfo?.let { info ->
                updateImeOptions(info.imeOptions)
            }
        }
        keyboardView = view
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastSpaceTapTime = 0L
        val currentCustomPath = prefs.customAudioPath
        if (currentCustomPath != lastCustomAudioPath) {
            lastCustomAudioPath = currentCustomPath
            soundEngine.reloadCustomSound()
        }
        keyboardView?.applyConfig(
            effectiveStyle = prefs.resolveEffectiveStyle(),
            showNumberRow = prefs.showNumberRow,
            isMuted = prefs.isMuted
        )
        keyboardView?.updateImeOptions(info?.imeOptions ?: EditorInfo.IME_NULL)
        updateAutoCapitalization()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd
        )
        updateAutoCapitalization()
    }

    override fun onTextKey(text: String, isSpecialKey: Boolean) {
        val ic = currentInputConnection ?: return
        lastSpaceTapTime = 0L
        ic.commitText(text, 1)
        soundEngine.playKeyTap(isSpecialKey = isSpecialKey, isBackspace = false)
        triggerHaptic(light = false)
        updateAutoCapitalization()
    }

    override fun onSpaceTap() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        var insertedDoublePeriod = false

        if (now - lastSpaceTapTime < DOUBLE_SPACE_PERIOD_MS) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString()
            if (before != null && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceTapTime = 0L
                insertedDoublePeriod = true
            }
        }

        if (!insertedDoublePeriod) {
            ic.commitText(" ", 1)
            lastSpaceTapTime = now
        }

        soundEngine.playKeyTap(isSpecialKey = true, isBackspace = false)
        triggerHaptic(light = false)
        updateAutoCapitalization()
    }

    override fun onMoveCursor(steps: Int) {
        if (steps == 0) return
        val keyCode = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val count = abs(steps).coerceAtMost(10)
        repeat(count) {
            sendDownUpKeyEvents(keyCode)
        }
        triggerHaptic(light = true)
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        lastSpaceTapTime = 0L
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        soundEngine.playKeyTap(isSpecialKey = false, isBackspace = true)
        triggerHaptic(light = false)
        updateAutoCapitalization()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        lastSpaceTapTime = 0L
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

        soundEngine.playKeyTap(isSpecialKey = true, isBackspace = false)
        triggerHaptic(light = false)
        updateAutoCapitalization()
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

    override fun onSwitchKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        } catch (_: Exception) {
            // Ignore picker errors on restricted windows
        }
    }

    override fun getClipboardText(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm?.hasPrimaryClip() != true) return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun updateAutoCapitalization() {
        val view = keyboardView ?: return
        if (!prefs.autoCapitalize) {
            view.setAutoShift(false)
            return
        }
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return

        val inputType = info.inputType
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        if (inputClass != InputType.TYPE_CLASS_TEXT) {
            view.setAutoShift(false)
            return
        }

        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (variation in NO_AUTO_CAP_VARIATIONS) {
            view.setAutoShift(false)
            return
        }

        val cursorCaps = try {
            ic.getCursorCapsMode(inputType)
        } catch (_: Exception) {
            0
        }
        if (cursorCaps != 0) {
            view.setAutoShift(true)
            return
        }

        val before = try {
            ic.getTextBeforeCursor(3, 0)?.toString()
        } catch (_: Exception) {
            null
        }
        val shouldCap = when {
            before.isNullOrEmpty() -> true
            before.endsWith("\n") -> true
            before.length >= 2 && before.last() == ' ' && before[before.length - 2] in SENTENCE_ENDINGS -> true
            else -> false
        }
        view.setAutoShift(shouldCap)
    }

    private fun triggerHaptic(light: Boolean) {
        if (!prefs.hapticEnabled) return
        try {
            val vibrator = resolveVibrator() ?: return
            if (!vibrator.hasVibrator()) return

            val durationMs = if (light) 8L else 16L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitude = if (light) 55 else 85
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
        private const val DOUBLE_SPACE_PERIOD_MS = 400L

        private val SENTENCE_ENDINGS = setOf('.', '!', '?')

        private val SUPPORTED_IME_ACTIONS = setOf(
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE
        )

        private val NO_AUTO_CAP_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI
        )
    }
}
