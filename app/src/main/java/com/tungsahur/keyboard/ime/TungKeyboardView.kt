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
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tungsahur.keyboard.R
import com.tungsahur.keyboard.data.TungPrefs
import kotlin.math.abs

class TungKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface KeyboardActionListener {
        fun onTextKey(text: String, isSpecialKey: Boolean = false)
        fun onSpaceTap()
        fun onMoveCursor(steps: Int)
        fun onBackspace()
        fun onEnter()
        fun onToggleMute(): Boolean
        fun onOpenSettings()
        fun onSwitchKeyboard()
        fun getClipboardText(): String?
    }

    private enum class KeyboardPage { LETTERS, SYMBOLS_1, SYMBOLS_2 }
    private enum class ShiftState { OFF, ON, CAPS_LOCK }

    private data class EmojiCategory(val label: String, val emojis: List<String>)

    var actionListener: KeyboardActionListener? = null

    private val btnToolbarEmoji: ImageButton
    private val btnToolbarClipboard: ImageButton
    private val btnToolbarMute: ImageButton
    private val btnToolbarSettings: ImageButton
    private val btnToolbarSwitch: ImageButton
    private val clipboardStrip: LinearLayout
    private val tvClipboardPreview: TextView
    private val btnClipboardClose: TextView
    private val keyRowsHost: LinearLayout

    private var currentStyle: TungPrefs.LayoutStyle = TungPrefs.LayoutStyle.SAMSUNG
    private var showNumberRow: Boolean = true
    private var currentPage: KeyboardPage = KeyboardPage.LETTERS
    private var isEmojiPanelOpen: Boolean = false
    private var selectedEmojiCategoryIndex: Int = 0
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapTime: Long = 0L
    private var currentImeOptions: Int = EditorInfo.IME_NULL
    private var currentClipboardText: String? = null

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

    private val hideClipboardRunnable = Runnable {
        hideClipboardStrip()
    }

    private val numberRow = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    private val letterRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ"),
        listOf("z", "x", "c", "v", "b", "n", "m")
    )

    private val spanishAccents = mapOf(
        "a" to "á",
        "e" to "é",
        "i" to "í",
        "o" to "ó",
        "u" to "ú",
        "n" to "ñ"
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

    private val emojiCategories = listOf(
        EmojiCategory(
            "Caras",
            listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣",
                "😂", "🙂", "😉", "😊", "😇", "🥰", "😍",
                "🤩", "😘", "😋", "😛", "😜", "🤪", "🤨",
                "🧐", "🤓", "😎", "🥳", "😏", "😒", "😞",
                "😔", "😟", "😕", "🙁", "😣", "😖", "😫",
                "😩", "🥺", "😢", "😭", "😤", "😠", "😡",
                "🤯", "😳", "🥵", "🥶", "😱", "😨", "😴"
            )
        ),
        EmojiCategory(
            "Gestos",
            listOf(
                "👍", "👎", "👌", "🤌", "🤏", "✌️", "🤞",
                "🤟", "🤘", "🤙", "👈", "👉", "👆", "👇",
                "☝️", "👋", "🤚", "🖐️", "✋", "👏", "🙌",
                "👐", "🤲", "🤝", "🙏", "💪", "🫡", "🫶"
            )
        ),
        EmojiCategory(
            "Corazones",
            listOf(
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤",
                "🤍", "🤎", "💔", "❤️‍🔥", "💕", "💞", "💓",
                "💗", "💖", "💘", "💝", "✨", "⭐", "🌟",
                "💫", "🎉", "🎊", "💯", "💢", "💬", "💤"
            )
        ),
        EmojiCategory(
            "Objetos",
            listOf(
                "📱", "💻", "⌨️", "🎧", "🎮", "🎵", "🎶",
                "📷", "🎬", "📚", "✏️", "📌", "🔑", "🔒",
                "💡", "⏰", "📅", "⚽", "🏀", "🏆", "🎯",
                "☕", "🍕", "🍔", "🌮", "🍰", "🚗", "✈️"
            )
        )
    )

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        LayoutInflater.from(context).inflate(R.layout.keyboard_root, this, true)

        btnToolbarEmoji = findViewById(R.id.btnToolbarEmoji)
        btnToolbarClipboard = findViewById(R.id.btnToolbarClipboard)
        btnToolbarMute = findViewById(R.id.btnToolbarMute)
        btnToolbarSettings = findViewById(R.id.btnToolbarSettings)
        btnToolbarSwitch = findViewById(R.id.btnToolbarSwitch)
        clipboardStrip = findViewById(R.id.clipboardStrip)
        tvClipboardPreview = findViewById(R.id.tvClipboardPreview)
        btnClipboardClose = findViewById(R.id.btnClipboardClose)
        keyRowsHost = findViewById(R.id.keyRowsHost)

        setupToolbar()
        rebuildCurrentPanel()
    }

    private fun setupToolbar() {
        btnToolbarEmoji.setOnClickListener {
            toggleEmojiPanel()
        }
        btnToolbarClipboard.setOnClickListener {
            handleClipboardButtonClick()
        }
        btnToolbarMute.setOnClickListener {
            val muted = actionListener?.onToggleMute() ?: false
            updateMuteIcon(muted)
        }
        btnToolbarSettings.setOnClickListener {
            actionListener?.onOpenSettings()
        }
        btnToolbarSwitch.setOnClickListener {
            actionListener?.onSwitchKeyboard()
        }
        tvClipboardPreview.setOnClickListener {
            val text = currentClipboardText
            if (!text.isNullOrEmpty()) {
                actionListener?.onTextKey(text, isSpecialKey = false)
                hideClipboardStrip()
            }
        }
        btnClipboardClose.setOnClickListener {
            hideClipboardStrip()
        }
    }

    fun applyConfig(
        effectiveStyle: TungPrefs.LayoutStyle,
        showNumberRow: Boolean,
        isMuted: Boolean
    ) {
        updateMuteIcon(isMuted)
        val layoutChanged = effectiveStyle != currentStyle || showNumberRow != this.showNumberRow
        currentStyle = effectiveStyle
        this.showNumberRow = showNumberRow
        if (layoutChanged) {
            rebuildCurrentPanel()
        }
    }

    fun updateMuteIcon(isMuted: Boolean) {
        btnToolbarMute.setImageResource(
            if (isMuted) R.drawable.ic_kb_sound_off else R.drawable.ic_kb_sound_on
        )
    }

    fun updateImeOptions(imeOptions: Int) {
        currentImeOptions = imeOptions
        enterButton?.text = resolveEnterLabel(imeOptions)
    }

    fun setAutoShift(shouldCapitalize: Boolean) {
        if (shiftState == ShiftState.CAPS_LOCK) return
        val next = if (shouldCapitalize) ShiftState.ON else ShiftState.OFF
        if (shiftState != next) {
            shiftState = next
            refreshShiftVisuals()
        }
    }

    private fun toggleEmojiPanel() {
        isEmojiPanelOpen = !isEmojiPanelOpen
        btnToolbarEmoji.alpha = if (isEmojiPanelOpen) 1.0f else 0.85f
        rebuildCurrentPanel()
    }

    private fun handleClipboardButtonClick() {
        handler.removeCallbacks(hideClipboardRunnable)
        if (clipboardStrip.visibility == View.VISIBLE) {
            hideClipboardStrip()
            return
        }
        val clip = actionListener?.getClipboardText()
        if (clip.isNullOrEmpty()) {
            currentClipboardText = null
            tvClipboardPreview.text = context.getString(R.string.clipboard_empty)
            tvClipboardPreview.alpha = 0.7f
            clipboardStrip.visibility = View.VISIBLE
            handler.postDelayed(hideClipboardRunnable, EMPTY_CLIPBOARD_HIDE_MS)
        } else {
            currentClipboardText = clip
            val preview = clip.replace('\n', ' ')
            tvClipboardPreview.text = context.getString(R.string.clipboard_paste_prefix, preview)
            tvClipboardPreview.alpha = 1.0f
            clipboardStrip.visibility = View.VISIBLE
        }
    }

    private fun hideClipboardStrip() {
        handler.removeCallbacks(hideClipboardRunnable)
        currentClipboardText = null
        clipboardStrip.visibility = View.GONE
    }

    private fun rebuildCurrentPanel() {
        stopBackspaceRepeat()
        keyRowsHost.removeAllViews()
        letterButtons.clear()
        shiftButton = null
        enterButton = null

        if (isEmojiPanelOpen) {
            buildEmojiPanel()
        } else {
            buildKeyboardRows()
        }
    }

    private fun buildKeyboardRows() {
        val rows = when (currentPage) {
            KeyboardPage.LETTERS -> letterRows
            KeyboardPage.SYMBOLS_1 -> symbolRows1
            KeyboardPage.SYMBOLS_2 -> symbolRows2
        }

        val includeNumbers = currentPage == KeyboardPage.LETTERS &&
            (currentStyle == TungPrefs.LayoutStyle.SAMSUNG || showNumberRow)

        if (includeNumbers) {
            keyRowsHost.addView(createRow(heightDp = NUMBER_ROW_HEIGHT_DP).apply {
                numberRow.forEach { digit ->
                    addView(
                        createCharacterKey(
                            rawChar = digit,
                            weight = 1.0f,
                            isSpecialStyle = false,
                            textSizeSp = 16f,
                            isNumberKey = true
                        )
                    )
                }
            })
        }

        // Letter / Symbol Row 1 (10 keys)
        keyRowsHost.addView(createRow().apply {
            rows[0].forEach { key -> addView(createCharacterKey(key)) }
        })

        // Letter / Symbol Row 2 (10 keys)
        keyRowsHost.addView(createRow().apply {
            rows[1].forEach { key -> addView(createCharacterKey(key)) }
        })

        // Row 3 (Shift or symbol-alt + 7 keys + Backspace)
        keyRowsHost.addView(createRow().apply {
            val leftMod = when (currentPage) {
                KeyboardPage.LETTERS -> createShiftKey()
                KeyboardPage.SYMBOLS_1 -> createPageSwitchKey("=\\<", KeyboardPage.SYMBOLS_2, 1.45f)
                KeyboardPage.SYMBOLS_2 -> {
                    val symLabel = if (currentStyle == TungPrefs.LayoutStyle.SAMSUNG) "!#1" else "?123"
                    createPageSwitchKey(symLabel, KeyboardPage.SYMBOLS_1, 1.45f)
                }
            }
            addView(leftMod)
            rows[2].forEach { key -> addView(createCharacterKey(key)) }
            addView(createBackspaceKey())
        })

        // Bottom Row (adaptive Samsung vs Compact)
        keyRowsHost.addView(createRow(isLastRow = true).apply {
            if (currentStyle == TungPrefs.LayoutStyle.SAMSUNG) {
                val modeKey = if (currentPage == KeyboardPage.LETTERS) {
                    createPageSwitchKey("!#1", KeyboardPage.SYMBOLS_1, 1.35f)
                } else {
                    createPageSwitchKey("ABC", KeyboardPage.LETTERS, 1.35f)
                }
                addView(modeKey)
                addView(createInlineEmojiKey())
                addView(createSpaceKey(weight = 4.3f))
                addView(createPeriodKeyWithCommaLongPress())
                addView(createEnterKey(weight = 1.6f))
            } else {
                val modeKey = if (currentPage == KeyboardPage.LETTERS) {
                    createPageSwitchKey("?123", KeyboardPage.SYMBOLS_1, 1.45f)
                } else {
                    createPageSwitchKey("ABC", KeyboardPage.LETTERS, 1.45f)
                }
                addView(modeKey)
                addView(createCommaKeyWithSettingsLongPress())
                addView(createSpaceKey(weight = 4.3f))
                addView(createCharacterKey(".", weight = 0.9f, isSpecialStyle = true))
                addView(createEnterKey(weight = 1.65f))
            }
        })

        refreshShiftVisuals()
    }

    private fun buildEmojiPanel() {
        val includeNumbers = currentStyle == TungPrefs.LayoutStyle.SAMSUNG || showNumberRow
        val gridHeightDp = if (includeNumbers) 190 else 150

        // Category tab bar
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(32)
            ).apply {
                bottomMargin = dp(4)
            }
        }
        emojiCategories.forEachIndexed { index, category ->
            val selected = index == selectedEmojiCategoryIndex
            val tab = TextView(context).apply {
                text = category.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (selected) R.color.kb_key_text else R.color.kb_tab_inactive
                    )
                )
                setBackgroundResource(if (selected) R.drawable.bg_key_special else 0)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1f
                ).apply {
                    val m = dp(2)
                    setMargins(m, 0, m, 0)
                }
                setOnClickListener {
                    if (selectedEmojiCategoryIndex != index) {
                        selectedEmojiCategoryIndex = index
                        rebuildCurrentPanel()
                    }
                }
            }
            tabBar.addView(tab)
        }
        keyRowsHost.addView(tabBar)

        // Scrollable 7-column emoji grid
        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(gridHeightDp)
            ).apply {
                bottomMargin = dp(6)
            }
        }
        val gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        }
        val emojis = emojiCategories[selectedEmojiCategoryIndex].emojis
        emojis.chunked(EMOJI_COLUMNS).forEach { chunk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                )
            }
            chunk.forEach { emoji ->
                val cell = TextView(context).apply {
                    text = emoji
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f
                    )
                    setOnClickListener {
                        actionListener?.onTextKey(emoji, isSpecialKey = false)
                    }
                }
                row.addView(cell)
            }
            // Pad incomplete final row so column widths stay uniform
            repeat(EMOJI_COLUMNS - chunk.size) {
                row.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
            gridContainer.addView(row)
        }
        scrollView.addView(gridContainer)
        keyRowsHost.addView(scrollView)

        // Bottom emoji panel navigation row: ABC | Space | Backspace
        keyRowsHost.addView(createRow(heightDp = 42, isLastRow = true).apply {
            val abcBtn = createBaseKey(
                label = "ABC",
                weight = 1.6f,
                backgroundRes = R.drawable.bg_key_special,
                textSizeSp = 14f,
                textColorRes = R.color.kb_key_special_text
            )
            abcBtn.setOnClickListener {
                isEmojiPanelOpen = false
                rebuildCurrentPanel()
            }
            addView(abcBtn)
            addView(createSpaceKey(weight = 4.2f))
            addView(createBackspaceKey(weight = 1.6f))
        })
    }

    private fun createRow(
        heightDp: Int = KEY_HEIGHT_DP,
        isLastRow: Boolean = false
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(heightDp)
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
        isSpecialStyle: Boolean = false,
        textSizeSp: Float = 20f,
        isNumberKey: Boolean = false
    ): TextView {
        val bgRes = if (isSpecialStyle) R.drawable.bg_key_special else R.drawable.bg_key_normal
        val colorRes = if (isSpecialStyle) R.color.kb_key_special_text else R.color.kb_key_text
        val isLetterKey = currentPage == KeyboardPage.LETTERS && !isSpecialStyle && !isNumberKey
        val btn = createBaseKey(
            label = if (isLetterKey) formatLetter(rawChar) else rawChar,
            weight = weight,
            backgroundRes = bgRes,
            textSizeSp = textSizeSp,
            textColorRes = colorRes,
            bold = false
        )
        btn.tag = rawChar
        if (isLetterKey) {
            letterButtons.add(btn)
        }
        btn.setOnClickListener { view ->
            val base = view.tag as? String ?: rawChar
            val output = if (isLetterKey) formatLetter(base) else base
            actionListener?.onTextKey(output, isSpecialKey = false)
            if (isLetterKey && shiftState == ShiftState.ON) {
                shiftState = ShiftState.OFF
                refreshShiftVisuals()
            }
        }

        // Long-press Spanish vowel accents (á, é, í, ó, ú, ñ)
        val accented = if (isLetterKey) spanishAccents[rawChar] else null
        if (accented != null) {
            btn.isLongClickable = true
            btn.setOnLongClickListener {
                val output = formatLetter(accented)
                actionListener?.onTextKey(output, isSpecialKey = false)
                if (shiftState == ShiftState.ON) {
                    shiftState = ShiftState.OFF
                    refreshShiftVisuals()
                }
                true
            }
        }
        return btn
    }

    private fun createInlineEmojiKey(): ImageView {
        return ImageView(context).apply {
            setImageResource(R.drawable.ic_kb_emoji)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundResource(R.drawable.bg_key_special)
            contentDescription = context.getString(R.string.cd_toolbar_emoji)
            isClickable = true
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                1.0f
            ).apply {
                val margin = dp(KEY_HORIZONTAL_MARGIN_DP)
                setMargins(margin, 0, margin, 0)
            }
            setOnClickListener {
                toggleEmojiPanel()
            }
        }
    }

    private fun createPeriodKeyWithCommaLongPress(): TextView {
        val btn = createCharacterKey(".", weight = 0.95f, isSpecialStyle = true)
        btn.isLongClickable = true
        btn.setOnLongClickListener {
            actionListener?.onTextKey(",", isSpecialKey = false)
            true
        }
        return btn
    }

    private fun createCommaKeyWithSettingsLongPress(): TextView {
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
            rebuildCurrentPanel()
        }
        return btn
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBackspaceKey(weight: Float = 1.45f): TextView {
        val btn = createBaseKey(
            label = "⌫",
            weight = weight,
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

    @SuppressLint("ClickableViewAccessibility")
    private fun createSpaceKey(weight: Float): TextView {
        val btn = createBaseKey(
            label = context.getString(R.string.key_space_label),
            weight = weight,
            backgroundRes = R.drawable.bg_key_space,
            textSizeSp = 13f,
            textColorRes = R.color.kb_space_text,
            bold = false
        )
        btn.maxLines = 1

        val swipeStepPx = dp(CURSOR_SWIPE_STEP_DP).toFloat().coerceAtLeast(16f)
        var lastSwipeX = 0f
        var didSwipe = false

        btn.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    lastSwipeX = event.x
                    didSwipe = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - lastSwipeX
                    if (abs(dx) >= swipeStepPx) {
                        val steps = (dx / swipeStepPx).toInt()
                        if (steps != 0) {
                            didSwipe = true
                            actionListener?.onMoveCursor(steps)
                            lastSwipeX += steps * swipeStepPx
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    if (!didSwipe) {
                        actionListener?.onSpaceTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    true
                }
                else -> false
            }
        }
        return btn
    }

    private fun createEnterKey(weight: Float): TextView {
        val btn = createBaseKey(
            label = resolveEnterLabel(currentImeOptions),
            weight = weight,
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
        handler.removeCallbacks(hideClipboardRunnable)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val NUMBER_ROW_HEIGHT_DP = 38
        private const val KEY_HEIGHT_DP = 46
        private const val ROW_GAP_DP = 6
        private const val KEY_HORIZONTAL_MARGIN_DP = 2
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
        private const val DOUBLE_TAP_CAPS_MS = 350L
        private const val CURSOR_SWIPE_STEP_DP = 18
        private const val EMPTY_CLIPBOARD_HIDE_MS = 1800L
        private const val EMOJI_COLUMNS = 7
    }
}
