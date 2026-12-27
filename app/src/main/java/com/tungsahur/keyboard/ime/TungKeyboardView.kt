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
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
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
        fun onOpenSettings()
    }

    private enum class KeyboardPage { LETTERS, SYMBOLS_1, SYMBOLS_2 }
    private enum class ShiftState { OFF, ON, CAPS_LOCK }

    var actionListener: KeyboardActionListener? = null

    private val rowsContainer: LinearLayout

    private var currentPage: KeyboardPage = KeyboardPage.LETTERS
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapTime: Long = 0L
    private var currentImeOptions: Int = EditorInfo.IME_NULL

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
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        LayoutInflater.from(context).inflate(R.layout.keyboard_root, this, true)
        rowsContainer = findViewById(R.id.keyboardRowsContainer)
        rebuildKeyboard()
    }

    fun updateImeOptions(imeOptions: Int) {
        currentImeOptions = imeOptions
        enterButton?.text = resolveEnterLabel(imeOptions)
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

        // Row 3 (Shift / symbol-alt + 7 keys + Backspace)
        rowsContainer.addView(createRow().apply {
            val leftMod = when (currentPage) {
                KeyboardPage.LETTERS -> createShiftKey()
                KeyboardPage.SYMBOLS_1 -> createPageSwitchKey("=\\<", KeyboardPage.SYMBOLS_2, 1.45f)
                KeyboardPage.SYMBOLS_2 -> createPageSwitchKey("?123", KeyboardPage.SYMBOLS_1, 1.45f)
            }
            addView(leftMod)
            rows[2].forEach { key -> addView(createCharacterKey(key)) }
            addView(createBackspaceKey())
        })

        // Row 4 (?123/ABC + Comma [long-press -> Settings] + Spacebar + Period + Enter)
        rowsContainer.addView(createRow(isLastRow = true).apply {
            val modeKey = if (currentPage == KeyboardPage.LETTERS) {
                createPageSwitchKey("?123", KeyboardPage.SYMBOLS_1, 1.45f)
            } else {
                createPageSwitchKey("ABC", KeyboardPage.LETTERS, 1.45f)
            }
            addView(modeKey)
            addView(createCommaKey())
            addView(createSpaceKey())
            addView(createCharacterKey(".", weight = 0.9f, isSpecialStyle = true))
            addView(createEnterKey())
        })

        refreshShiftVisuals()
    }

    private fun createRow(isLastRow: Boolean = false): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(KEY_HEIGHT_DP)
            ).apply {
                bottomMargin = if (isLastRow) 0 else dp(ROW_GAP_DP)
            }
        }
    }

    private fun createBaseKey(
        label: String,
        weight: Float,
        backgroundRes: Int,
        textSizeSp: Float,
        textColorRes: Int = R.color.kb_key_text,
        bold: Boolean = false
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTextColor(ContextCompat.getColor(context, textColorRes))
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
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
        val colorRes = if (isSpecialStyle) R.color.kb_key_special_text else R.color.kb_key_text
        val btn = createBaseKey(
            label = formatLetter(rawChar),
            weight = weight,
            backgroundRes = bgRes,
            textSizeSp = 20f,
            textColorRes = colorRes,
            bold = false
        )
        btn.tag = rawChar
        if (currentPage == KeyboardPage.LETTERS && !isSpecialStyle) {
            letterButtons.add(btn)
        }
        btn.setOnClickListener { view ->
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

    private fun createCommaKey(): TextView {
        val btn = createCharacterKey(",", weight = 0.9f, isSpecialStyle = true)
        btn.isLongClickable = true
        btn.setOnLongClickListener {
            actionListener?.onOpenSettings()
            true
        }
        return btn
    }

    private fun createShiftKey(): TextView {
        val btn = createBaseKey(
            label = "⇧",
            weight = 1.45f,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 19f,
            textColorRes = R.color.kb_key_special_text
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
            textSizeSp = 14f,
            textColorRes = R.color.kb_key_special_text,
            bold = false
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
            textSizeSp = 19f,
            textColorRes = R.color.kb_key_special_text
        )
        btn.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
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
            weight = 4.3f,
            backgroundRes = R.drawable.bg_key_space,
            textSizeSp = 13f,
            textColorRes = R.color.kb_space_text,
            bold = false
        )
        btn.maxLines = 1
        btn.setOnClickListener {
            actionListener?.onTextKey(" ", isSpecialKey = true)
        }
        return btn
    }

    private fun createEnterKey(): TextView {
        val btn = createBaseKey(
            label = resolveEnterLabel(currentImeOptions),
            weight = 1.65f,
            backgroundRes = R.drawable.bg_key_special,
            textSizeSp = 15f,
            textColorRes = R.color.kb_key_text,
            bold = false
        )
        enterButton = btn
        btn.setOnClickListener {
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

    private fun stopBackspaceRepeat() {
        isBackspaceHeld = false
        handler.removeCallbacks(backspaceRepeatRunnable)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopBackspaceRepeat()
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val KEY_HEIGHT_DP = 48
        private const val ROW_GAP_DP = 7
        private const val KEY_HORIZONTAL_MARGIN_DP = 2
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
        private const val DOUBLE_TAP_CAPS_MS = 350L
    }
}
