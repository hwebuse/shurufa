package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.KeyboardPalette
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 轻量级纯 Canvas 26 键主键盘。
 * - 第一排 Q~P：点击字母，上滑输入 1~0
 * - 第二排 A~L：点击字母，上滑输入 @ # $ % & * ( ) -
 * - 第三排 Z~M：参考百度手机输入法习惯，上滑中文 ？ ~ ： ； ！ ， 。（英文自动半角）
 * - 长按 C / V：快捷输出中文引号 “ / ”
 * - 空格键：左右滑移光标
 * - 退格键：轻触单删、长按连删、左滑批量快删并触发 3 秒撤销
 * - 多点触控（按 pointerId 独立追踪，快速双指盲打不漏键）
 */
class QwertyKeyboardView(context: Context) : View(context) {

    enum class ShiftState { OFF, ONCE, CAPS }

    interface Listener {
        fun onCommitText(text: String, isFunctionFeedback: Boolean = false)
        fun onShiftChanged(state: ShiftState)
        fun onBackspaceTap()
        fun onBackspaceRepeat()
        fun onBackspaceSwipeStart()
        fun onBackspaceSwipeStep()
        fun onBackspaceSwipeEnd()
        fun onCursorMove(deltaSteps: Int)
        fun onSwitchToNumeric()
        fun onSymbolPanelClicked()
        fun onToggleChineseMode()
        fun onShowImePicker()
        fun onEnterPressed()
        fun onKeyPopupShow(centerXInKeyboard: Float, topYInKeyboard: Float, label: String, highlight: Boolean)
        fun onKeyPopupHide()
        fun onHaptic(isFunctionKey: Boolean)
        fun onHapticTick()
    }

    var listener: Listener? = null

    private enum class KeyKind {
        LETTER, SHIFT, BACKSPACE, NUMERIC, SYMBOL, LANG, SPACE, COMMA_EXCLAM, PERIOD_QUESTION, ENTER
    }

    private data class KeyModel(
        val id: String,
        val kind: KeyKind,
        val char: Char? = null,
        val weight: Float,
        val hitRect: RectF = RectF(),
        val drawRect: RectF = RectF()
    )

    private class PointerState(
        val key: KeyModel,
        val startX: Float,
        val startY: Float,
        var lastX: Float,
        var swipeUpActive: Boolean = false,
        var longPressSecondaryActive: Boolean = false,
        var cursorDragging: Boolean = false,
        var cursorAnchorX: Float = startX,
        var backspaceSwiping: Boolean = false,
        var backspaceAnchorX: Float = startX,
        var repeatFired: Boolean = false,
        var runnable: Runnable? = null
    )

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var effectiveChineseMode: Boolean = true
    private var passwordMode: Boolean = false
    private var shiftState: ShiftState = ShiftState.OFF
    private var enterLabel: String = "换行"
    private var isLandscape: Boolean = false

    private val rows = mutableListOf<List<KeyModel>>()
    private val activePointers = mutableMapOf<Int, PointerState>()
    private var lastShiftTapTime = 0L

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val funcTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.85f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        buildKeyModels()
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    fun updateState(
        config: ImeConfig,
        effectiveChineseMode: Boolean,
        passwordMode: Boolean,
        shiftState: ShiftState,
        enterLabel: String,
        isLandscape: Boolean
    ) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.effectiveChineseMode = effectiveChineseMode
        this.passwordMode = passwordMode
        this.shiftState = shiftState
        this.enterLabel = enterLabel
        this.isLandscape = isLandscape
        if (heightChanged) {
            requestLayout()
        }
        invalidate()
    }

    fun cancelActiveTouches() {
        activePointers.values.forEach { st -> st.runnable?.let(mainHandler::removeCallbacks) }
        activePointers.clear()
        listener?.onKeyPopupHide()
        invalidate()
    }

    private fun buildKeyModels() {
        rows.clear()
        rows.add(SwipeSymbolMap.ROW_1_KEYS.map { KeyModel(it.toString(), KeyKind.LETTER, it, 1f) })
        rows.add(SwipeSymbolMap.ROW_2_KEYS.map { KeyModel(it.toString(), KeyKind.LETTER, it, 1f) })
        rows.add(buildList {
            add(KeyModel("shift", KeyKind.SHIFT, weight = 1.5f))
            SwipeSymbolMap.ROW_3_KEYS.forEach { add(KeyModel(it.toString(), KeyKind.LETTER, it, 1f)) }
            add(KeyModel("backspace", KeyKind.BACKSPACE, weight = 1.5f))
        })
        rows.add(
            listOf(
                KeyModel("123", KeyKind.NUMERIC, weight = 1.15f),
                KeyModel("lang", KeyKind.LANG, weight = 1.05f),
                KeyModel("comma_exclam", KeyKind.COMMA_EXCLAM, weight = 1.0f),
                KeyModel("space", KeyKind.SPACE, weight = 3.25f),
                KeyModel("period_question", KeyKind.PERIOD_QUESTION, weight = 1.0f),
                KeyModel("sym", KeyKind.SYMBOL, weight = 1.05f),
                KeyModel("enter", KeyKind.ENTER, weight = 1.5f)
            )
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val baseRowDp = if (isLandscape) 40f else 54f
        val scale = config.heightScalePercent / 100f
        val verticalPadDp = if (isLandscape) 6f else 10f
        val totalHeight = ((baseRowDp * 4f + verticalPadDp) * scale * density).roundToInt()
        setMeasuredDimension(width, totalHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w.toFloat(), h.toFloat())
    }

    private fun layoutKeys(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val sidePad = 3f * density
        val topPad = 5f * density
        val bottomPad = 4f * density
        val gapX = 2.5f * density
        val gapY = 4f * density

        val contentW = w - sidePad * 2f
        val rowH = (h - topPad - bottomPad) / 4f
        val unitW = contentW / 10f

        rows.forEachIndexed { rIdx, keys ->
            val top = topPad + rIdx * rowH
            val bottom = top + rowH
            if (rIdx == 1) {
                // 第二排 A~L：左右各留半个键宽，同时扩大边缘 A/L 点击热区防止误触落空
                val startX = sidePad + unitW * 0.5f
                keys.forEachIndexed { cIdx, key ->
                    val drawLeft = startX + cIdx * unitW
                    val drawRight = drawLeft + unitW
                    val hitLeft = if (cIdx == 0) 0f else drawLeft
                    val hitRight = if (cIdx == keys.lastIndex) w else drawRight
                    key.hitRect.set(hitLeft, top, hitRight, bottom)
                    key.drawRect.set(drawLeft + gapX, top + gapY, drawRight - gapX, bottom - gapY)
                }
            } else {
                var cursorX = sidePad
                keys.forEachIndexed { cIdx, key ->
                    val keyW = unitW * key.weight
                    val hitLeft = if (cIdx == 0) 0f else cursorX
                    val hitRight = if (cIdx == keys.lastIndex) w else cursorX + keyW
                    key.hitRect.set(hitLeft, top, hitRight, bottom)
                    key.drawRect.set(cursorX + gapX, top + gapY, cursorX + keyW - gapX, bottom - gapY)
                    cursorX += keyW
                }
            }
        }
    }

    private fun findKey(x: Float, y: Float): KeyModel? {
        if (rows.isEmpty()) return null
        val rowIdx = when {
            y < rows[0][0].hitRect.bottom -> 0
            y < rows[1][0].hitRect.bottom -> 1
            y < rows[2][0].hitRect.bottom -> 2
            else -> 3
        }
        return rows[rowIdx].firstOrNull { x >= it.hitRect.left && x <= it.hitRect.right }
            ?: rows[rowIdx].minByOrNull { abs(it.drawRect.centerX() - x) }
    }

    private fun isKeyPressed(key: KeyModel): Boolean =
        activePointers.values.any { it.key === key }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = palette.keyboardBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val radius = 7f * density
        val letterSize = if (isLandscape) 17f * density else 21f * density
        val funcSize = if (isLandscape) 12.5f * density else 14f * density
        val hintSize = if (isLandscape) 8.5f * density else 10f * density
        val showHints = config.showSwipeHints

        for (row in rows) {
            for (key in row) {
                val rect = key.drawRect
                val pressed = isKeyPressed(key)

                // Subtle bottom shadow
                shadowPaint.color = palette.keyShadow
                canvas.drawRoundRect(
                    rect.left,
                    rect.top + 1.5f * density,
                    rect.right,
                    rect.bottom + 1.5f * density,
                    radius,
                    radius,
                    shadowPaint
                )

                keyPaint.color = when (key.kind) {
                    KeyKind.ENTER -> if (pressed) palette.accentPressedBg else palette.accentBg
                    KeyKind.SHIFT -> when {
                        shiftState != ShiftState.OFF -> if (pressed) palette.accentPressedBg else palette.accentBg
                        pressed -> palette.funcKeyPressedBg
                        else -> palette.funcKeyBg
                    }
                    KeyKind.BACKSPACE, KeyKind.NUMERIC, KeyKind.SYMBOL, KeyKind.LANG ->
                        if (pressed) palette.funcKeyPressedBg else palette.funcKeyBg
                    KeyKind.LETTER, KeyKind.SPACE, KeyKind.COMMA_EXCLAM, KeyKind.PERIOD_QUESTION ->
                        if (pressed) palette.keyPressedBg else palette.keyBg
                }
                canvas.drawRoundRect(rect, radius, radius, keyPaint)

                when (key.kind) {
                    KeyKind.LETTER -> {
                        val ch = key.char!!
                        val display = if (config.uppercaseKeycaps || shiftState != ShiftState.OFF) {
                            ch.uppercaseChar().toString()
                        } else {
                            ch.toString()
                        }
                        if (showHints) {
                            val hint = config.swipeSymbolMap.symbolFor(ch, effectiveChineseMode)
                            if (!hint.isNullOrEmpty()) {
                                hintTextPaint.textSize = hintSize
                                hintTextPaint.color = palette.hintText
                                val fmH = hintTextPaint.fontMetrics
                                val hintY = rect.top + 3.5f * density - fmH.ascent
                                canvas.drawText(hint, rect.centerX(), hintY, hintTextPaint)
                            }
                        }
                        mainTextPaint.textSize = letterSize
                        mainTextPaint.color = palette.keyText
                        val offsetY = if (showHints) 5f * density else 0f
                        drawCenteredText(canvas, display, rect.centerX(), rect.centerY() + offsetY, mainTextPaint)
                    }
                    KeyKind.SHIFT -> {
                        iconPaint.color = if (shiftState != ShiftState.OFF) palette.accentText else palette.keyText
                        CanvasIcons.drawShift(
                            canvas,
                            rect.centerX(),
                            rect.centerY(),
                            if (isLandscape) 16f * density else 20f * density,
                            iconPaint,
                            filled = shiftState != ShiftState.OFF,
                            capsBar = shiftState == ShiftState.CAPS
                        )
                    }
                    KeyKind.BACKSPACE -> {
                        iconPaint.color = palette.keyText
                        CanvasIcons.drawBackspace(
                            canvas,
                            rect.centerX(),
                            rect.centerY(),
                            if (isLandscape) 18f * density else 22f * density,
                            iconPaint
                        )
                    }
                    KeyKind.NUMERIC -> {
                        funcTextPaint.textSize = funcSize
                        funcTextPaint.color = palette.keyText
                        drawCenteredText(canvas, "123", rect.centerX(), rect.centerY(), funcTextPaint)
                    }
                    KeyKind.SYMBOL -> {
                        funcTextPaint.textSize = funcSize
                        funcTextPaint.color = palette.keyText
                        drawCenteredText(canvas, "符", rect.centerX(), rect.centerY(), funcTextPaint)
                    }
                    KeyKind.LANG -> {
                        funcTextPaint.textSize = funcSize
                        funcTextPaint.color = palette.keyText
                        val label = if (passwordMode) "En" else if (effectiveChineseMode) "中" else "En"
                        drawCenteredText(canvas, label, rect.centerX(), rect.centerY(), funcTextPaint)
                    }
                    KeyKind.SPACE -> {
                        mainTextPaint.textSize = if (isLandscape) 11f * density else 12.5f * density
                        mainTextPaint.color = palette.hintText
                        val label = when {
                            passwordMode -> "Shurufa · 无联想"
                            effectiveChineseMode -> "空格 · 滑移光标"
                            else -> "Space · 滑移光标"
                        }
                        drawCenteredText(canvas, label, rect.centerX(), rect.centerY(), mainTextPaint)
                    }
                    KeyKind.COMMA_EXCLAM -> {
                        val tapSym = if (effectiveChineseMode) "，" else ","
                        val swipeSym = if (effectiveChineseMode) "！" else "!"
                        if (showHints) {
                            hintTextPaint.textSize = hintSize + 0.5f * density
                            hintTextPaint.color = palette.hintText
                            val fmH = hintTextPaint.fontMetrics
                            val hintY = rect.top + 3.5f * density - fmH.ascent
                            canvas.drawText(swipeSym, rect.centerX(), hintY, hintTextPaint)
                        }
                        mainTextPaint.textSize = letterSize
                        mainTextPaint.color = palette.keyText
                        val offsetY = if (showHints) 5f * density else 0f
                        drawCenteredText(canvas, tapSym, rect.centerX(), rect.centerY() + offsetY, mainTextPaint)
                    }
                    KeyKind.PERIOD_QUESTION -> {
                        val tapSym = if (effectiveChineseMode) "。" else "."
                        val swipeSym = if (effectiveChineseMode) "？" else "?"
                        if (showHints) {
                            hintTextPaint.textSize = hintSize + 0.5f * density
                            hintTextPaint.color = palette.hintText
                            val fmH = hintTextPaint.fontMetrics
                            val hintY = rect.top + 3.5f * density - fmH.ascent
                            canvas.drawText(swipeSym, rect.centerX(), hintY, hintTextPaint)
                        }
                        mainTextPaint.textSize = letterSize
                        mainTextPaint.color = palette.keyText
                        val offsetY = if (showHints) 5f * density else 0f
                        drawCenteredText(canvas, tapSym, rect.centerX(), rect.centerY() + offsetY, mainTextPaint)
                    }
                    KeyKind.ENTER -> {
                        funcTextPaint.textSize = funcSize
                        funcTextPaint.color = palette.accentText
                        drawCenteredText(canvas, enterLabel, rect.centerX(), rect.centerY(), funcTextPaint)
                    }
                }
            }
        }
    }

    private fun drawCenteredText(canvas: Canvas, text: String, cx: Float, cy: Float, paint: Paint) {
        val fm = paint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, cx, baseline, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(index)
                val y = event.getY(index)
                val key = findKey(x, y) ?: return true
                val state = PointerState(key, x, y, x)
                activePointers[pointerId] = state
                handlePointerDown(state)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val state = activePointers[pid] ?: continue
                    handlePointerMove(state, event.getX(i), event.getY(i))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val state = activePointers.remove(pointerId)
                if (state != null) {
                    handlePointerUp(state, cancelled = false)
                }
                if (activePointers.isEmpty()) {
                    listener?.onKeyPopupHide()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointers.values.forEach { handlePointerUp(it, cancelled = true) }
                activePointers.clear()
                listener?.onKeyPopupHide()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePointerDown(state: PointerState) {
        val key = state.key
        val isFunc = key.kind != KeyKind.LETTER && key.kind != KeyKind.SPACE &&
            key.kind != KeyKind.COMMA_EXCLAM && key.kind != KeyKind.PERIOD_QUESTION
        listener?.onHaptic(isFunctionKey = isFunc)

        when (key.kind) {
            KeyKind.COMMA_EXCLAM -> {
                val tapSym = if (effectiveChineseMode) "，" else ","
                if (config.showKeyPopup) {
                    listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, tapSym, false)
                }
            }
            KeyKind.PERIOD_QUESTION -> {
                val tapSym = if (effectiveChineseMode) "。" else "."
                if (config.showKeyPopup) {
                    listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, tapSym, false)
                }
            }
            KeyKind.LETTER -> {
                val ch = key.char!!
                if (config.showKeyPopup) {
                    val display = if (shiftState != ShiftState.OFF) ch.uppercaseChar().toString() else ch.toString()
                    listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, display, false)
                }
                val r = Runnable {
                    if (!state.swipeUpActive) {
                        val secondary = SwipeSymbolMap.LONG_PRESS_SECONDARY[ch]
                        val fallback = config.swipeSymbolMap.symbolFor(ch, effectiveChineseMode)
                        val label = secondary ?: fallback
                        if (!label.isNullOrEmpty()) {
                            state.longPressSecondaryActive = true
                            listener?.onHapticTick()
                            if (config.showKeyPopup) {
                                listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, label, true)
                            }
                        }
                    }
                }
                state.runnable = r
                mainHandler.postDelayed(r, LONG_PRESS_DELAY_MS)
            }
            KeyKind.SHIFT -> {
                val r = Runnable {
                    state.repeatFired = true
                    shiftState = if (shiftState == ShiftState.CAPS) ShiftState.OFF else ShiftState.CAPS
                    listener?.onHapticTick()
                    listener?.onShiftChanged(shiftState)
                    invalidate()
                }
                state.runnable = r
                mainHandler.postDelayed(r, LONG_PRESS_DELAY_MS)
            }
            KeyKind.BACKSPACE -> {
                val r = object : Runnable {
                    override fun run() {
                        if (!state.backspaceSwiping) {
                            state.repeatFired = true
                            listener?.onBackspaceRepeat()
                            listener?.onHapticTick()
                            mainHandler.postDelayed(this, BACKSPACE_REPEAT_INTERVAL_MS)
                        }
                    }
                }
                state.runnable = r
                mainHandler.postDelayed(r, BACKSPACE_REPEAT_INITIAL_MS)
            }
            KeyKind.LANG -> {
                val r = Runnable {
                    state.repeatFired = true
                    listener?.onHapticTick()
                    listener?.onShowImePicker()
                }
                state.runnable = r
                mainHandler.postDelayed(r, LONG_PRESS_DELAY_MS)
            }
            KeyKind.SPACE -> {
                val r = Runnable {
                    if (!state.cursorDragging) {
                        state.repeatFired = true
                        listener?.onHapticTick()
                        listener?.onShowImePicker()
                    }
                }
                state.runnable = r
                mainHandler.postDelayed(r, 520L)
            }
            else -> Unit
        }
    }

    private fun handlePointerMove(state: PointerState, x: Float, y: Float) {
        val key = state.key
        val dx = x - state.startX
        val dy = y - state.startY
        state.lastX = x

        when (key.kind) {
            KeyKind.LETTER -> {
                val ch = key.char!!
                val thresholdPx = config.swipeUpThresholdDp * density
                val cancelSlopPx = 10f * density
                if (abs(dx) > cancelSlopPx || abs(dy) > cancelSlopPx) {
                    state.runnable?.let(mainHandler::removeCallbacks)
                    state.runnable = null
                }
                if (!state.longPressSecondaryActive) {
                    if (!state.swipeUpActive && -dy >= thresholdPx && abs(dx) < (-dy) * 1.45f) {
                        val sym = config.swipeSymbolMap.symbolFor(ch, effectiveChineseMode)
                        if (!sym.isNullOrEmpty()) {
                            state.swipeUpActive = true
                            listener?.onHapticTick()
                            if (config.showKeyPopup) {
                                listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, sym, true)
                            }
                        }
                    } else if (state.swipeUpActive && -dy < thresholdPx * 0.65f) {
                        state.swipeUpActive = false
                        if (config.showKeyPopup) {
                            val display = if (shiftState != ShiftState.OFF) ch.uppercaseChar().toString() else ch.toString()
                            listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, display, false)
                        }
                    }
                }
            }
            KeyKind.COMMA_EXCLAM -> {
                val thresholdPx = config.swipeUpThresholdDp * density
                val tapSym = if (effectiveChineseMode) "，" else ","
                val swipeSym = if (effectiveChineseMode) "！" else "!"
                if (!state.swipeUpActive && -dy >= thresholdPx && abs(dx) < (-dy) * 1.45f) {
                    state.swipeUpActive = true
                    listener?.onHapticTick()
                    if (config.showKeyPopup) {
                        listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, swipeSym, true)
                    }
                } else if (state.swipeUpActive && -dy < thresholdPx * 0.65f) {
                    state.swipeUpActive = false
                    if (config.showKeyPopup) {
                        listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, tapSym, false)
                    }
                }
            }
            KeyKind.PERIOD_QUESTION -> {
                val thresholdPx = config.swipeUpThresholdDp * density
                val tapSym = if (effectiveChineseMode) "。" else "."
                val swipeSym = if (effectiveChineseMode) "？" else "?"
                if (!state.swipeUpActive && -dy >= thresholdPx && abs(dx) < (-dy) * 1.45f) {
                    state.swipeUpActive = true
                    listener?.onHapticTick()
                    if (config.showKeyPopup) {
                        listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, swipeSym, true)
                    }
                } else if (state.swipeUpActive && -dy < thresholdPx * 0.65f) {
                    state.swipeUpActive = false
                    if (config.showKeyPopup) {
                        listener?.onKeyPopupShow(key.drawRect.centerX(), key.drawRect.top, tapSym, false)
                    }
                }
            }
            KeyKind.SPACE -> {
                val startSlop = 12f * density
                val stepPx = 14f * density
                if (!state.cursorDragging && abs(dx) >= startSlop) {
                    state.runnable?.let(mainHandler::removeCallbacks)
                    state.runnable = null
                    state.cursorDragging = true
                    state.cursorAnchorX = x
                    listener?.onHapticTick()
                }
                if (state.cursorDragging) {
                    val delta = x - state.cursorAnchorX
                    val steps = (delta / stepPx).toInt()
                    if (steps != 0) {
                        state.cursorAnchorX += steps * stepPx
                        listener?.onCursorMove(steps)
                        listener?.onHapticTick()
                    }
                }
            }
            KeyKind.BACKSPACE -> {
                val swipeStartPx = 14f * density
                val swipeStepPx = 18f * density
                if (!state.backspaceSwiping && state.startX - x >= swipeStartPx) {
                    state.runnable?.let(mainHandler::removeCallbacks)
                    state.runnable = null
                    state.backspaceSwiping = true
                    state.backspaceAnchorX = x
                    listener?.onBackspaceSwipeStart()
                    listener?.onBackspaceSwipeStep()
                    listener?.onHapticTick()
                } else if (state.backspaceSwiping) {
                    val movedLeft = state.backspaceAnchorX - x
                    if (movedLeft >= swipeStepPx) {
                        val steps = (movedLeft / swipeStepPx).toInt().coerceAtMost(5)
                        state.backspaceAnchorX -= steps * swipeStepPx
                        repeat(steps) {
                            listener?.onBackspaceSwipeStep()
                        }
                        listener?.onHapticTick()
                    } else if (x > state.backspaceAnchorX) {
                        state.backspaceAnchorX = x
                    }
                }
            }
            else -> Unit
        }
    }

    private fun handlePointerUp(state: PointerState, cancelled: Boolean) {
        state.runnable?.let(mainHandler::removeCallbacks)
        state.runnable = null

        val key = state.key
        if (key.kind == KeyKind.BACKSPACE && state.backspaceSwiping) {
            listener?.onBackspaceSwipeEnd()
            return
        }
        if (cancelled) return

        when (key.kind) {
            KeyKind.LETTER -> {
                val ch = key.char!!
                when {
                    state.swipeUpActive -> {
                        val sym = config.swipeSymbolMap.symbolFor(ch, effectiveChineseMode)
                        if (!sym.isNullOrEmpty()) {
                            listener?.onCommitText(sym)
                        }
                    }
                    state.longPressSecondaryActive -> {
                        val secondary = SwipeSymbolMap.LONG_PRESS_SECONDARY[ch]
                            ?: config.swipeSymbolMap.symbolFor(ch, effectiveChineseMode)
                        if (!secondary.isNullOrEmpty()) {
                            listener?.onCommitText(secondary)
                        }
                    }
                    else -> {
                        val out = if (shiftState != ShiftState.OFF) {
                            ch.uppercaseChar().toString()
                        } else {
                            ch.toString()
                        }
                        listener?.onCommitText(out)
                        if (shiftState == ShiftState.ONCE) {
                            shiftState = ShiftState.OFF
                            listener?.onShiftChanged(shiftState)
                        }
                    }
                }
            }
            KeyKind.SHIFT -> {
                if (!state.repeatFired) {
                    val now = System.currentTimeMillis()
                    shiftState = when {
                        shiftState == ShiftState.CAPS -> ShiftState.OFF
                        now - lastShiftTapTime <= DOUBLE_TAP_MS && shiftState == ShiftState.ONCE -> ShiftState.CAPS
                        shiftState == ShiftState.ONCE -> ShiftState.OFF
                        else -> ShiftState.ONCE
                    }
                    lastShiftTapTime = now
                    listener?.onShiftChanged(shiftState)
                }
            }
            KeyKind.BACKSPACE -> {
                if (!state.repeatFired) {
                    listener?.onBackspaceTap()
                }
            }
            KeyKind.NUMERIC -> listener?.onSwitchToNumeric()
            KeyKind.SYMBOL -> listener?.onSymbolPanelClicked()
            KeyKind.LANG -> {
                if (!state.repeatFired) {
                    listener?.onToggleChineseMode()
                }
            }
            KeyKind.COMMA_EXCLAM -> {
                val out = if (state.swipeUpActive) {
                    if (effectiveChineseMode) "！" else "!"
                } else {
                    if (effectiveChineseMode) "，" else ","
                }
                listener?.onCommitText(out)
            }
            KeyKind.PERIOD_QUESTION -> {
                val out = if (state.swipeUpActive) {
                    if (effectiveChineseMode) "？" else "?"
                } else {
                    if (effectiveChineseMode) "。" else "."
                }
                listener?.onCommitText(out)
            }
            KeyKind.SPACE -> {
                if (!state.cursorDragging && !state.repeatFired) {
                    listener?.onCommitText(" ")
                }
            }
            KeyKind.ENTER -> listener?.onEnterPressed()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelActiveTouches()
    }

    private companion object {
        const val LONG_PRESS_DELAY_MS = 460L
        const val DOUBLE_TAP_MS = 350L
        const val BACKSPACE_REPEAT_INITIAL_MS = 420L
        const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
    }
}
