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
import kotlin.math.roundToInt

/**
 * 专用数字输入界面（纯 Canvas，符合 SPEC.md 4.2 三分区布局）。
 * - 左侧双列符号区（4 行容纳 + - * / = : @ %）
 * - 中间大号 3×4 九宫格数字（1-9、0、.）
 * - 右侧操作列（退格、空格、返回主键盘、回车/完成/搜索）
 */
class NumericKeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onCommitText(text: String)
        fun onBackspaceTap()
        fun onBackspaceRepeat()
        fun onBackspaceSwipeStart()
        fun onBackspaceSwipeStep()
        fun onBackspaceSwipeEnd()
        fun onReturnToQwerty()
        fun onEnterPressed()
        fun onHaptic(isFunctionKey: Boolean)
        fun onHapticTick()
    }

    var listener: Listener? = null

    private enum class CellKind { TEXT, DIGIT, BACKSPACE, SPACE, RETURN, ENTER }

    private data class Cell(
        val kind: CellKind,
        val label: String,
        val row: Int,
        val startUnit: Float,
        val spanUnit: Float,
        val rect: RectF = RectF()
    )

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var enterLabel: String = "换行"
    private var isLandscape: Boolean = false

    private val cells = mutableListOf<Cell>()
    private var activeCell: Cell? = null
    private var downX = 0f
    private var swipeAnchorX = 0f
    private var isSwipingBackspace = false
    private var repeatFired = false
    private var repeatRunnable: Runnable? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.85f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        buildCells()
    }

    private fun buildCells() {
        cells.clear()
        // Total units per row = 10.0f:
        // Left ops: 1.1 + 1.1 = 2.2f | Center digits: 3 * 2.0 = 6.0f | Right ops: 1.8f
        val leftOps = listOf(
            "+" to "-",
            "*" to "/",
            "=" to ":",
            "@" to "%"
        )
        val digits = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
        val rightLabels = listOf(
            CellKind.BACKSPACE to "⌫",
            CellKind.SPACE to "空格",
            CellKind.RETURN to "ABC",
            CellKind.ENTER to enterLabel
        )

        for (r in 0..3) {
            val (op1, op2) = leftOps[r]
            cells.add(Cell(CellKind.TEXT, op1, r, 0f, 1.1f))
            cells.add(Cell(CellKind.TEXT, op2, r, 1.1f, 1.1f))
            if (r < 3) {
                digits[r].forEachIndexed { idx, d ->
                    cells.add(Cell(CellKind.DIGIT, d, r, 2.2f + idx * 2.0f, 2.0f))
                }
            } else {
                cells.add(Cell(CellKind.DIGIT, "0", r, 2.2f, 4.0f))
                cells.add(Cell(CellKind.TEXT, ".", r, 6.2f, 2.0f))
            }
            val (rk, rl) = rightLabels[r]
            cells.add(Cell(rk, rl, r, 8.2f, 1.8f))
        }
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    fun updateState(config: ImeConfig, enterLabel: String, isLandscape: Boolean) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.enterLabel = enterLabel
        this.isLandscape = isLandscape
        if (heightChanged) {
            requestLayout()
        }
        invalidate()
    }

    fun cancelActiveTouches() {
        repeatRunnable?.let(mainHandler::removeCallbacks)
        repeatRunnable = null
        activeCell = null
        isSwipingBackspace = false
        repeatFired = false
        invalidate()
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
        val sidePad = 3f * density
        val topPad = 5f * density
        val bottomPad = 4f * density
        val gapX = 2.5f * density
        val gapY = 4f * density
        val contentW = w - sidePad * 2f
        val rowH = (h - topPad - bottomPad) / 4f
        val unitW = contentW / 10f

        for (cell in cells) {
            val l = sidePad + cell.startUnit * unitW + gapX
            val r = sidePad + (cell.startUnit + cell.spanUnit) * unitW - gapX
            val t = topPad + cell.row * rowH + gapY
            val b = topPad + (cell.row + 1) * rowH - gapY
            cell.rect.set(l, t, r, b)
        }
    }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = palette.keyboardBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val radius = 7f * density
        for (cell in cells) {
            val pressed = activeCell === cell
            val rect = cell.rect
            shadowPaint.color = palette.keyShadow
            canvas.drawRoundRect(rect.left, rect.top + 1.5f * density, rect.right, rect.bottom + 1.5f * density, radius, radius, shadowPaint)

            keyPaint.color = when (cell.kind) {
                CellKind.ENTER -> if (pressed) palette.accentPressedBg else palette.accentBg
                CellKind.DIGIT -> if (pressed) palette.keyPressedBg else palette.keyBg
                CellKind.TEXT -> if (pressed) palette.funcKeyPressedBg else if (cell.label == ".") palette.keyBg else palette.funcKeyBg
                CellKind.BACKSPACE, CellKind.SPACE, CellKind.RETURN ->
                    if (pressed) palette.funcKeyPressedBg else palette.funcKeyBg
            }
            canvas.drawRoundRect(rect, radius, radius, keyPaint)

            if (cell.kind == CellKind.BACKSPACE) {
                iconPaint.color = palette.keyText
                CanvasIcons.drawBackspace(
                    canvas,
                    rect.centerX(),
                    rect.centerY(),
                    if (isLandscape) 18f * density else 21f * density,
                    iconPaint
                )
            } else {
                val label = if (cell.kind == CellKind.ENTER) enterLabel else cell.label
                val paint = if (cell.kind == CellKind.ENTER || cell.kind == CellKind.RETURN) boldPaint else textPaint
                paint.textSize = when (cell.kind) {
                    CellKind.DIGIT -> if (isLandscape) 19f * density else 24f * density
                    CellKind.TEXT -> if (isLandscape) 16f * density else 18f * density
                    CellKind.ENTER, CellKind.RETURN, CellKind.SPACE -> if (isLandscape) 12.5f * density else 14f * density
                    CellKind.BACKSPACE -> 18f * density
                }
                paint.color = if (cell.kind == CellKind.ENTER) palette.accentText else palette.keyText
                val fm = paint.fontMetrics
                val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(label, rect.centerX(), baseline, paint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cell = cells.firstOrNull { it.rect.contains(event.x, event.y) }
                    ?: cells.minByOrNull {
                        val dx = it.rect.centerX() - event.x
                        val dy = it.rect.centerY() - event.y
                        dx * dx + dy * dy
                    } ?: return true
                activeCell = cell
                downX = event.x
                swipeAnchorX = event.x
                isSwipingBackspace = false
                repeatFired = false
                val isFunc = cell.kind != CellKind.DIGIT && cell.kind != CellKind.TEXT
                listener?.onHaptic(isFunctionKey = isFunc)

                if (cell.kind == CellKind.BACKSPACE) {
                    val r = object : Runnable {
                        override fun run() {
                            if (!isSwipingBackspace) {
                                repeatFired = true
                                listener?.onBackspaceRepeat()
                                listener?.onHapticTick()
                                mainHandler.postDelayed(this, 55L)
                            }
                        }
                    }
                    repeatRunnable = r
                    mainHandler.postDelayed(r, 420L)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val cell = activeCell ?: return true
                if (cell.kind == CellKind.BACKSPACE) {
                    val swipeStartPx = 14f * density
                    val swipeStepPx = 18f * density
                    if (!isSwipingBackspace && downX - event.x >= swipeStartPx) {
                        repeatRunnable?.let(mainHandler::removeCallbacks)
                        repeatRunnable = null
                        isSwipingBackspace = true
                        swipeAnchorX = event.x
                        listener?.onBackspaceSwipeStart()
                        listener?.onBackspaceSwipeStep()
                        listener?.onHapticTick()
                    } else if (isSwipingBackspace) {
                        val movedLeft = swipeAnchorX - event.x
                        if (movedLeft >= swipeStepPx) {
                            val steps = (movedLeft / swipeStepPx).toInt().coerceAtMost(5)
                            swipeAnchorX -= steps * swipeStepPx
                            repeat(steps) { listener?.onBackspaceSwipeStep() }
                            listener?.onHapticTick()
                        } else if (event.x > swipeAnchorX) {
                            swipeAnchorX = event.x
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                repeatRunnable?.let(mainHandler::removeCallbacks)
                repeatRunnable = null
                val cell = activeCell
                val swiped = isSwipingBackspace
                val repeated = repeatFired
                activeCell = null
                isSwipingBackspace = false
                repeatFired = false
                invalidate()

                if (cell == null) return true
                if (cell.kind == CellKind.BACKSPACE && swiped) {
                    listener?.onBackspaceSwipeEnd()
                    return true
                }
                when (cell.kind) {
                    CellKind.DIGIT, CellKind.TEXT -> listener?.onCommitText(cell.label)
                    CellKind.SPACE -> listener?.onCommitText(" ")
                    CellKind.BACKSPACE -> if (!repeated) listener?.onBackspaceTap()
                    CellKind.RETURN -> listener?.onReturnToQwerty()
                    CellKind.ENTER -> listener?.onEnterPressed()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val swiped = isSwipingBackspace
                cancelActiveTouches()
                if (swiped) listener?.onBackspaceSwipeEnd()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelActiveTouches()
    }
}
