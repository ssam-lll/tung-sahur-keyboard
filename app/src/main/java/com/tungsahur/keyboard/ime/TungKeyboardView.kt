package com.tungsahur.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tungsahur.keyboard.R

class TungKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface KeyboardActionListener {
        fun onTextKey(text: String, isSpecialKey: Boolean = false)
        fun onBackspace()
        fun onEnter()
        fun onSahurBurst()
        fun onToggleMute(): Boolean
        fun onOpenSettings()
    }

    private enum class KeyboardPage { LETTERS, SYMBOLS_1, SYMBOLS_2 }
    private enum class ShiftState { OFF, ON, CAPS_LOCK }

    var actionListener: KeyboardActionListener? = null

    private val ivMascot: ImageView
    private val tvComboBadge: TextView
    private val btnSahurBurst: TextView
    private val btnMute: TextView
    private val btnSettings: TextView
    private val rowsContainer: LinearLayout
    private val effectsOverlay: FrameLayout

    private var currentPage: KeyboardPage = KeyboardPage.LETTERS
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapTime: Long = 0L
    private var currentImeOptions: Int = EditorInfo.IME_NULL
    private var lastPressedAnchor: View? = null

    private val letterButtons = mutableListOf<TextView>()
    private var shiftButton: TextView? = null
    private var enterButton: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var isBackspaceHeld = false
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isBackspaceHeld) return
            actionListener?.onBackspace()
            handler.postDelayed(this, BACKSPACE_REPEAT_INTERVAL_MS)
        }
    }

    private val resetComboBadgeRunnable = Runnable {
        tvComboBadge.text = context.getString(R.string.toolbar_combo_ready)
    }

    private val letterRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ"),
        listOf("z", "x", "c", "v", "b", "n", "m")
    )

    private val symbolRows1 = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/"),
        listOf("*", "\"", "'", ":", ";", "!", "?")
    )

    private val symbolRows2 = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆"),
        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\"),
        listOf("¡", "¿", "[", "]", "<", ">", "_")
    )

    init {
        LayoutInflater.from(context).inflate(R.layout.keyboard_root, this, true)
        ivMascot = findViewById(R.id.ivMascot)
        tvComboBadge = findViewById(R.id.tvComboBadge)
        btnSahurBurst = findViewById(R.id.btnSahurBurst)
        btnMute = findViewById(R.id.btnMute)
        btnSettings = findViewById(R.id.btnSettings)
        rowsContainer = findViewById(R.id.keyboardRowsContainer)
        effectsOverlay = findViewById(R.id.effectsOverlay)

        setupToolbar()
        rebuildKeyboard()
    }

    private fun setupToolbar() {
        ivMascot.setOnClickListener {
            lastPressedAnchor = ivMascot
            actionListener?.onSahurBurst()
        }
        btnSahurBurst.setOnClickListener {
            lastPressedAnchor = btnSahurBurst
            actionListener?.onSahurBurst()
        }
        btnMute.setOnClickListener {
            val muted = actionListener?.onToggleMute() ?: false
            updateMuteState(muted)
        }
        btnSettings.setOnClickListener {
            actionListener?.onOpenSettings()
        }
    }

    fun updateMuteState(isMuted: Boolean) {
        btnMute.text = if (isMuted) "🔇" else "🔊"
        btnMute.alpha = if (isMuted) 0.65f else 1.0f
    }

    fun updateImeOptions(imeOptions: Int) {
        currentImeOptions = imeOptions
        enterButton?.text = resolveEnterLabel(imeOptions)
    }

    fun showHitFeedback(
        comboCount: Int,
        isComboTriggered: Boolean,
        visualEffectsEnabled: Boolean,
        isBackspace: Boolean = false
    ) {
        bounceMascot(strong = isComboTriggered)

        handler.removeCallbacks(resetComboBadgeRunnable)
        if (comboCount > 1) {
            tvComboBadge.text = context.getString(R.string.toolbar_combo_format, comboCount)
            if (isComboTriggered) {
                popView(tvComboBadge, 1.22f)
            }
        } else {
            tvComboBadge.text = context.getString(R.string.toolbar_combo_ready)
        }
        handler.postDelayed(resetComboBadgeRunnable, COMBO_BADGE_RESET_MS)

        if (visualEffectsEnabled) {
            val popupText = when {
                isComboTriggered -> "🔥 TUNG x$comboCount!"
                isBackspace -> "THOCK!"
                else -> "TUNG!"
            }
            spawnFloatingPopup(
                anchor = lastPressedAnchor,
                text = popupText,
                isBig = isComboTriggered
            )
        }
    }

    fun showSahurBurstFeedback(visualEffectsEnabled: Boolean) {
        bounceMascot(strong = true)
        tvComboBadge.text = "🔥 TUNG TUNG SAHUR!"
        popView(tvComboBadge, 1.25f)
        handler.removeCallbacks(resetComboBadgeRunnable)
        handler.postDelayed(resetComboBadgeRunnable, COMBO_BADGE_RESET_MS)

        if (visualEffectsEnabled) {
            spawnFloatingPopup(
                anchor = lastPressedAnchor ?: ivMascot,
                text = "🥁 SAHUR!!",
                isBig = true
            )
        }
    }

    private fun rebuildKeyboard() {
        stopBackspaceRepeat()
        rowsContainer.removeAllViews()
        letterButtons.clear()
        shiftButton = null
        enterButton = null

        val rows = when (currentPage) {
            KeyboardPage.LETTERS -> letterRows
            KeyboardPage.SYMBOLS_1 -> symbolRows1
            KeyboardPage.SYMBOLS_2 -> symbolRows2
        }

        // Row 1 (10 keys)
        rowsContainer.addView(createRow().apply {
            rows[0].forEach { key -> addView(createCharacterKey(key)) }
        })

        // Row 2 (10 keys)
        rowsContainer.addView(createRow().apply {
            rows[1].forEach { key -> addView(createCharacterKey(key)) }
        })

        // Row 3 (Left mod + 7 keys + Backspace)
        rowsContainer.addView(createRow().apply {
            val leftMod = when (currentPage) {
                KeyboardPage.LETTERS -> createShiftKey()
                KeyboardPage.SYMBOLS_1 -> createPageSwitchKey("=\\<", KeyboardPage.SYMBOLS_2, 1.45f)
                KeyboardPage.SYMBOLS_2 -> createPageSwitchKey("123", KeyboardPage.SYMBOLS_1, 1.45f)
            }
            addView(leftMod)
            rows[2].forEach { key -> addView(createCharacterKey(key)) }
            addView(createBackspaceKey())
        })

        // Row 4 (Mode switch + Comma + Spacebar + Period + Enter)
        rowsContainer.addView(createRow().apply {
            val modeKey = if (currentPage == KeyboardPage.LETTERS) {
                createPageSwitchKey("123", KeyboardPage.SYMBOLS_1, 1.4f)
            } else {
                createPageSwitchKey("ABC", KeyboardPage.LETTERS, 1.4f)
            }
            addView(modeKey)
            addView(createCharacterKey(",", weight = 0.85f, isSpecialStyle = true))
            addView(createSpaceKey())
            addView(createCharacterKey(".", weight = 0.85f, isSpecialStyle = true))
            addView(createEnterKey())
        })

        refreshShiftVisuals()
    }

    private fun createRow(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(KEY_HEIGHT_DP)
            ).apply {
                bottomMargin = dp(ROW_GAP_DP)
            }
        }
    }

    private fun createBaseKey(
        label: String,
        weight: Float,
        backgroundRes: Int,
        textSizeSp: Float
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTextColor(ContextCompat.getColor(context, R.color.text_cream))
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(backgroundRes)
            isClickable = true
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                weight
            ).apply {
                val margin = dp(KEY_HORIZONTAL_MARGIN_DP)
                setMargins(margin, 0, margin, 0)
            }
        }
    }

    private fun createCharacterKey(
        rawChar: String,
        weight: Float = 1.0f,
        isSpecialStyle: Boolean = false
    ): TextView {
        val bgRes = if (isSpecialStyle) R.drawable.bg_key_special else R.drawable.bg_key_normal
        val btn = createBaseKey(
            label = formatLetter(rawChar),
            weight = weight,
            backgroundRes = bgRes,
            textSizeSp = 19f
        )
        btn.tag = rawChar
        if (currentPage == KeyboardPage.LETTERS && !isSpecialStyle) {
            letterButtons.add(btn)
        }
        btn.setOnClickListener { view ->
            lastPressedAnchor = view
            val base = view.tag as? String ?: rawChar
            val output = if (currentPage == KeyboardPage.LETTERS && !isSpecialStyle) {
                formatLetter(base)
            } else {
                base
            }
            actionListener?.onTextKey(output, isSpecialKey = false)
            if (currentPage == KeyboardPage.LETTERS && !isSpecialStyle && shiftState == ShiftState.ON) {
                shiftState = ShiftState.OFF
                refreshShiftVisuals()
            }
        }
        return btn
    }

    private fun createShiftKey(): TextView {
        val btn = createBaseKey(
            label = "⇧",
            weight = 1.45f,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 18f
        )
        shiftButton = btn
        btn.setOnClickListener {
            val now = SystemClock.uptimeMillis()
            shiftState = when (shiftState) {
                ShiftState.OFF -> ShiftState.ON
                ShiftState.ON -> {
                    if (now - lastShiftTapTime <= DOUBLE_TAP_CAPS_MS) {
                        ShiftState.CAPS_LOCK
                    } else {
                        ShiftState.OFF
                    }
                }
                ShiftState.CAPS_LOCK -> ShiftState.OFF
            }
            lastShiftTapTime = now
            refreshShiftVisuals()
        }
        return btn
    }

    private fun createPageSwitchKey(label: String, target: KeyboardPage, weight: Float): TextView {
        val btn = createBaseKey(
            label = label,
            weight = weight,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 14f
        )
        btn.setOnClickListener {
            currentPage = target
            rebuildKeyboard()
        }
        return btn
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBackspaceKey(): TextView {
        val btn = createBaseKey(
            label = "⌫",
            weight = 1.45f,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 18f
        )
        btn.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    lastPressedAnchor = view
                    isBackspaceHeld = true
                    actionListener?.onBackspace()
                    handler.removeCallbacks(backspaceRepeatRunnable)
                    handler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    stopBackspaceRepeat()
                    true
                }
                else -> false
            }
        }
        return btn
    }

    private fun createSpaceKey(): TextView {
        val btn = createBaseKey(
            label = context.getString(R.string.key_space_label),
            weight = 4.4f,
            backgroundRes = R.drawable.bg_key_space,
            textSizeSp = 11.5f
        )
        btn.maxLines = 1
        btn.setOnClickListener { view ->
            lastPressedAnchor = view
            actionListener?.onTextKey(" ", isSpecialKey = true)
        }
        return btn
    }

    private fun createEnterKey(): TextView {
        val btn = createBaseKey(
            label = resolveEnterLabel(currentImeOptions),
            weight = 1.7f,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 14f
        )
        enterButton = btn
        btn.setOnClickListener { view ->
            lastPressedAnchor = view
            actionListener?.onEnter()
        }
        return btn
    }

    private fun formatLetter(raw: String): String {
        return if (currentPage == KeyboardPage.LETTERS && shiftState != ShiftState.OFF) {
            raw.uppercase()
        } else {
            raw
        }
    }

    private fun refreshShiftVisuals() {
        shiftButton?.let { btn ->
            btn.isSelected = shiftState != ShiftState.OFF
            btn.text = when (shiftState) {
                ShiftState.OFF -> "⇧"
                ShiftState.ON -> "⬆"
                ShiftState.CAPS_LOCK -> "⇪"
            }
        }
        letterButtons.forEach { btn ->
            val base = btn.tag as? String ?: return@forEach
            btn.text = formatLetter(base)
        }
    }

    private fun resolveEnterLabel(imeOptions: Int): String {
        if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return "↵"
        }
        return when (imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> context.getString(R.string.key_enter_search)
            EditorInfo.IME_ACTION_SEND -> context.getString(R.string.key_enter_send)
            EditorInfo.IME_ACTION_GO -> context.getString(R.string.key_enter_go)
            EditorInfo.IME_ACTION_NEXT -> context.getString(R.string.key_enter_next)
            EditorInfo.IME_ACTION_DONE -> context.getString(R.string.key_enter_done)
            else -> "↵"
        }
    }

    private fun bounceMascot(strong: Boolean) {
        ivMascot.animate().cancel()
        val scale = if (strong) 1.32f else 1.18f
        val tilt = if (strong) -14f else -7f
        ivMascot.animate()
            .scaleX(scale)
            .scaleY(scale)
            .rotation(tilt)
            .setDuration(75L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                ivMascot.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotation(0f)
                    .setDuration(150L)
                    .setInterpolator(OvershootInterpolator(2.2f))
                    .start()
            }
            .start()
    }

    private fun popView(view: View, scale: Float) {
        view.animate().cancel()
        view.animate()
            .scaleX(scale)
            .scaleY(scale)
            .setDuration(80L)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(140L)
                    .start()
            }
            .start()
    }

    private fun spawnFloatingPopup(anchor: View?, text: String, isBig: Boolean) {
        if (effectsOverlay.width == 0 || effectsOverlay.height == 0) return

        while (effectsOverlay.childCount >= MAX_CONCURRENT_POPUPS) {
            effectsOverlay.removeViewAt(0)
        }

        val popup = TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isBig) 18f else 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isBig) R.color.tung_popup_gold else R.color.tung_popup_orange
                )
            )
            setShadowLayer(4f, 0f, 2f, ContextCompat.getColor(context, R.color.wood_bg_dark))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        popup.measure(
            MeasureSpec.makeMeasureSpec(effectsOverlay.width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(effectsOverlay.height, MeasureSpec.AT_MOST)
        )

        val anchorPoint = computeAnchorCenter(anchor)
        val startX = (anchorPoint.first - popup.measuredWidth / 2f)
            .coerceIn(dp(8).toFloat(), (effectsOverlay.width - popup.measuredWidth - dp(8)).coerceAtLeast(0).toFloat())
        val startY = (anchorPoint.second - popup.measuredHeight)
            .coerceIn(dp(4).toFloat(), (effectsOverlay.height - popup.measuredHeight).coerceAtLeast(0).toFloat())

        popup.x = startX
        popup.y = startY
        popup.scaleX = 0.7f
        popup.scaleY = 0.7f
        popup.alpha = 1f

        effectsOverlay.addView(popup)

        val travelY = dp(if (isBig) 62 else 46).toFloat()
        val duration = if (isBig) 560L else 400L

        popup.animate()
            .translationYBy(-travelY)
            .scaleX(if (isBig) 1.25f else 1.08f)
            .scaleY(if (isBig) 1.25f else 1.08f)
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                effectsOverlay.removeView(popup)
            }
            .start()
    }

    private fun computeAnchorCenter(anchor: View?): Pair<Float, Float> {
        if (anchor == null || anchor.width == 0 || anchor.height == 0) {
            return Pair(effectsOverlay.width / 2f, effectsOverlay.height * 0.45f)
        }
        val overlayLoc = IntArray(2)
        val anchorLoc = IntArray(2)
        effectsOverlay.getLocationInWindow(overlayLoc)
        anchor.getLocationInWindow(anchorLoc)
        val centerX = (anchorLoc[0] - overlayLoc[0]) + anchor.width / 2f
        val topY = (anchorLoc[1] - overlayLoc[1]).toFloat()
        return Pair(centerX, topY)
    }

    private fun stopBackspaceRepeat() {
        isBackspaceHeld = false
        handler.removeCallbacks(backspaceRepeatRunnable)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopBackspaceRepeat()
        handler.removeCallbacks(resetComboBadgeRunnable)
        effectsOverlay.removeAllViews()
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val KEY_HEIGHT_DP = 46
        private const val ROW_GAP_DP = 6
        private const val KEY_HORIZONTAL_MARGIN_DP = 2
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
        private const val DOUBLE_TAP_CAPS_MS = 350L
        private const val COMBO_BADGE_RESET_MS = 1600L
        private const val MAX_CONCURRENT_POPUPS = 8
    }
}
