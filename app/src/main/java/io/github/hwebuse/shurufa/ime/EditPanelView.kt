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
 * 快捷编辑面板（纯 Canvas，固定与主键盘等高）：
 * - 一键全选、复制、剪切、粘贴、清空
 * - 上下左右方向微调键（长按连发）+ 行首/行尾 + 退格 + 返回键盘 + 回车动作
 */
class EditPanelView(context: Context) : View(context) {

    enum class Action {
        SELECT_ALL, COPY, CUT, PASTE, CLEAR_ALL,
        HOME, END, UP, DOWN, LEFT, RIGHT,
        BACKSPACE, RETURN_KEYBOARD, ENTER
    }

    interface Listener {
        fun onEditAction(action: Action)
        fun onHaptic(isFunctionKey: Boolean)
        fun onHapticTick()
    }

    var listener: Listener? = null

    private data class Cell(
        val action: Action,
        val label: String,
        val row: Int,
        val startCol: Float,
        val spanCol: Float,
        val isAccent: Boolean = false,
        val isDanger: Boolean = false,
        val isRepeatable: Boolean = false,
        val rect: RectF = RectF()
    )

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var isLandscape: Boolean = false
    private var enterLabel: String = "换行"

    private val cells = listOf(
        Cell(Action.SELECT_ALL, "全选", 0, 0f, 1f),
        Cell(Action.COPY, "复制", 0, 1f, 1f),
        Cell(Action.CUT, "剪切", 0, 2f, 1f),
        Cell(Action.PASTE, "粘贴", 0, 3f, 1f),

        Cell(Action.HOME, "行首", 1, 0f, 1f),
        Cell(Action.UP, "↑", 1, 1f, 1f, isRepeatable = true),
        Cell(Action.END, "行尾", 1, 2f, 1f),
        Cell(Action.CLEAR_ALL, "清空", 1, 3f, 1f, isDanger = true),

        Cell(Action.LEFT, "←", 2, 0f, 1f, isRepeatable = true),
        Cell(Action.DOWN, "↓", 2, 1f, 1f, isRepeatable = true),
        Cell(Action.RIGHT, "→", 2, 2f, 1f, isRepeatable = true),
        Cell(Action.BACKSPACE, "⌫", 2, 3f, 1f, isRepeatable = true),

        Cell(Action.RETURN_KEYBOARD, "← 返回键盘", 3, 0f, 2.5f),
        Cell(Action.ENTER, "换行", 3, 2.5f, 1.5f, isAccent = true)
    )

    private var activeCell: Cell? = null
    private var repeatFired = false
    private var repeatRunnable: Runnable? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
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
        if (heightChanged) requestLayout()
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
        val pad = 5f * density
        val gap = 4f * density
        val colW = (w - pad * 2f) / 4f
        val rowH = (h - pad * 2f) / 4f
        for (cell in cells) {
            val l = pad + cell.startCol * colW + gap / 2f
            val r = pad + (cell.startCol + cell.spanCol) * colW - gap / 2f
            val t = pad + cell.row * rowH + gap / 2f
            val b = pad + (cell.row + 1) * rowH - gap / 2f
            cell.rect.set(l, t, r, b)
        }
    }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = palette.keyboardBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val r = 8f * density
        for (cell in cells) {
            val pressed = activeCell === cell
            val rect = cell.rect
            shadowPaint.color = palette.keyShadow
            canvas.drawRoundRect(rect.left, rect.top + 1.5f * density, rect.right, rect.bottom + 1.5f * density, r, r, shadowPaint)

            keyPaint.color = when {
                cell.isAccent -> if (pressed) palette.accentPressedBg else palette.accentBg
                cell.isDanger -> if (pressed) palette.accentBg else palette.undoBg
                cell.action == Action.RETURN_KEYBOARD -> if (pressed) palette.funcKeyPressedBg else palette.funcKeyBg
                else -> if (pressed) palette.keyPressedBg else palette.keyBg
            }
            canvas.drawRoundRect(rect, r, r, keyPaint)

            val label = if (cell.action == Action.ENTER) enterLabel else cell.label
            textPaint.color = when {
                cell.isAccent -> palette.accentText
                cell.isDanger -> if (pressed) palette.accentText else palette.undoText
                else -> palette.keyText
            }
            textPaint.textSize = when (cell.action) {
                Action.UP, Action.DOWN, Action.LEFT, Action.RIGHT, Action.BACKSPACE -> 19f * density
                else -> 14f * density
            }
            val fm = textPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, rect.centerX(), baseline, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cell = cells.firstOrNull { it.rect.contains(event.x, event.y) } ?: return true
                activeCell = cell
                repeatFired = false
                listener?.onHaptic(isFunctionKey = true)
                if (cell.isRepeatable) {
                    val r = object : Runnable {
                        override fun run() {
                            repeatFired = true
                            listener?.onEditAction(cell.action)
                            listener?.onHapticTick()
                            mainHandler.postDelayed(this, 65L)
                        }
                    }
                    repeatRunnable = r
                    mainHandler.postDelayed(r, 380L)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                repeatRunnable?.let(mainHandler::removeCallbacks)
                repeatRunnable = null
                val cell = activeCell
                val repeated = repeatFired
                activeCell = null
                repeatFired = false
                invalidate()
                if (cell != null && !repeated) {
                    listener?.onEditAction(cell.action)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                repeatRunnable?.let(mainHandler::removeCallbacks)
                repeatRunnable = null
                activeCell = null
                repeatFired = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        repeatRunnable?.let(mainHandler::removeCallbacks)
        repeatRunnable = null
    }
}
