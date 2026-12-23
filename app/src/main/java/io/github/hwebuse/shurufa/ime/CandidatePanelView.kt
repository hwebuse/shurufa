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
import io.github.hwebuse.shurufa.engine.Candidate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 展开态多行候选词网格面板（纯 Canvas，可垂直拖拽滚动，支持点击上屏与长按置顶/删除）。
 */
class CandidatePanelView(context: Context) : View(context) {

    interface Listener {
        fun onCandidateSelected(candidate: Candidate)
        fun onCandidateLongPressed(candidate: Candidate)
        fun onClosePanel()
    }

    var listener: Listener? = null

    private data class Cell(val candidate: Candidate, val rect: RectF)

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var isLandscape: Boolean = false
    private var candidates: List<Candidate> = emptyList()
    private val cells = ArrayList<Cell>()

    private var scrollYOffset = 0f
    private var contentHeight = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var longPressFired = false
    private var pressedCell: Cell? = null
    private var longPressRunnable: Runnable? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    fun updateConfig(config: ImeConfig, isLandscape: Boolean) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.isLandscape = isLandscape
        if (heightChanged) requestLayout()
        invalidate()
    }

    fun setCandidates(items: List<Candidate>) {
        candidates = items
        scrollYOffset = 0f
        layoutCells()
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
        layoutCells()
    }

    private fun layoutCells() {
        cells.clear()
        val w = width.toFloat()
        if (w <= 0f || candidates.isEmpty()) {
            contentHeight = 0f
            return
        }
        val padX = 6f * density
        val padY = 6f * density
        val gap = 5f * density
        val cols = if (isLandscape) 6 else 4
        val colW = (w - padX * 2f - gap * (cols - 1)) / cols
        val rowH = 44f * density

        var col = 0
        var row = 0
        for (c in candidates) {
            val span = when {
                c.displayWord.length >= 6 -> cols.coerceAtMost(3)
                c.displayWord.length >= 4 -> 2
                else -> 1
            }.coerceAtMost(cols)
            if (col + span > cols) {
                col = 0
                row++
            }
            val left = padX + col * (colW + gap)
            val right = left + span * colW + (span - 1) * gap
            val top = padY + row * (rowH + gap)
            cells.add(Cell(c, RectF(left, top, right, top + rowH)))
            col += span
        }
        contentHeight = padY * 2f + (row + 1) * rowH + row * gap
    }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = palette.keyboardBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.translate(0f, -scrollYOffset)

        val r = 7f * density
        for (cell in cells) {
            val rect = cell.rect
            if (rect.bottom < scrollYOffset || rect.top > scrollYOffset + height) continue
            val pressed = pressedCell === cell
            cardPaint.color = if (pressed) palette.keyPressedBg else palette.keyBg
            canvas.drawRoundRect(rect, r, r, cardPaint)

            if (cell.candidate.pinned) {
                pinPaint.color = palette.accentBg
                canvas.drawCircle(rect.left + 8f * density, rect.top + 8f * density, 2.5f * density, pinPaint)
            }

            val suffix = cell.candidate.wubiSuffix
            val hasSuffix = !suffix.isNullOrEmpty()
            val showHint = !hasSuffix && config.showWubiReverseHint && !cell.candidate.wubiHint.isNullOrEmpty()
            textPaint.color = palette.keyText
            textPaint.textSize = when {
                cell.candidate.displayWord.length >= 5 -> 13f * density
                else -> 16f * density
            }
            val fm = textPaint.fontMetrics
            val cy = if (showHint) rect.centerY() - 5f * density else rect.centerY()
            val baseline = cy - (fm.ascent + fm.descent) / 2f

            if (hasSuffix) {
                val wordW = textPaint.measureText(cell.candidate.displayWord)
                hintPaint.color = palette.hintText
                hintPaint.textSize = 11f * density
                val sufW = hintPaint.measureText(suffix!!)
                val totalW = wordW + 1.5f * density + sufW
                val startX = rect.centerX() - totalW / 2f
                val oldAlign = textPaint.textAlign
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(cell.candidate.displayWord, startX, baseline, textPaint)
                textPaint.textAlign = oldAlign

                val oldHintAlign = hintPaint.textAlign
                hintPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(suffix, startX + wordW + 1.5f * density, baseline, hintPaint)
                hintPaint.textAlign = oldHintAlign
            } else {
                canvas.drawText(cell.candidate.displayWord, rect.centerX(), baseline, textPaint)
            }

            if (showHint) {
                hintPaint.color = palette.hintText
                hintPaint.textSize = 9.5f * density
                val fmH = hintPaint.fontMetrics
                val hintBaseline = rect.bottom - 5f * density - fmH.descent
                canvas.drawText(cell.candidate.wubiHint!!, rect.centerX(), hintBaseline, hintPaint)
            }
        }
        canvas.restore()

        dividerPaint.color = palette.divider
        canvas.drawLine(0f, 0f, width.toFloat(), 0f, dividerPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val maxScroll = max(0f, contentHeight - height)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastY = event.y
                dragging = false
                longPressFired = false
                val adjY = event.y + scrollYOffset
                pressedCell = cells.firstOrNull { it.rect.contains(event.x, adjY) }
                pressedCell?.let { cell ->
                    val r = Runnable {
                        if (!dragging) {
                            longPressFired = true
                            listener?.onCandidateLongPressed(cell.candidate)
                        }
                    }
                    longPressRunnable = r
                    mainHandler.postDelayed(r, 450L)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dyTotal = event.y - downY
                val dxTotal = event.x - downX
                if (!dragging && (abs(dyTotal) > 8f * density || abs(dxTotal) > 8f * density)) {
                    dragging = true
                    longPressRunnable?.let(mainHandler::removeCallbacks)
                    longPressRunnable = null
                    pressedCell = null
                }
                if (dragging && maxScroll > 0f) {
                    val dy = lastY - event.y
                    scrollYOffset = (scrollYOffset + dy).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                val target = pressedCell
                pressedCell = null
                invalidate()
                if (!dragging && !longPressFired && target != null) {
                    listener?.onCandidateSelected(target.candidate)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                pressedCell = null
                dragging = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        longPressRunnable?.let(mainHandler::removeCallbacks)
        longPressRunnable = null
    }
}
