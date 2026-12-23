package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import io.github.hwebuse.shurufa.config.KeyboardPalette
import kotlin.math.roundToInt

/**
 * 顶部工具条（40dp 原生 Canvas View）。
 * - 常规空输入态：表情/搜图、剪贴板、编辑、简/繁、设置、收起键盘
 * - 退格快删撤销态：3 秒「撤销删除 (N字)」+ 取消
 * - 密码框熔断态：🔒 隐私保护中 · 无联想 + 设置 / 收起
 */
class ToolbarView(context: Context) : View(context) {

    interface Listener {
        fun onEmojiClicked()
        fun onClipboardClicked()
        fun onEditPanelClicked()
        fun onToggleTraditional()
        fun onSettingsClicked()
        fun onHideKeyboard()
        fun onUndoDeleteClicked()
        fun onDismissUndoClicked()
    }

    var listener: Listener? = null

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var traditionalMode: Boolean = false
    private var passwordMode: Boolean = false
    private var undoCharCount: Int = 0

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private data class Slot(val id: String, val label: String, val rect: RectF = RectF())

    private val slots = mutableListOf<Slot>()
    private var pressedIndex = -1
    private val tempRect = RectF()

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    fun updateState(
        traditionalMode: Boolean,
        passwordMode: Boolean,
        undoCharCount: Int
    ) {
        this.traditionalMode = traditionalMode
        this.passwordMode = passwordMode
        this.undoCharCount = undoCharCount
        rebuildSlots()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (40f * density).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildSlots()
    }

    private fun rebuildSlots() {
        slots.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        when {
            !passwordMode && undoCharCount > 0 -> {
                val closeW = 48f * density
                slots.add(Slot(ID_UNDO, "撤销删除（${undoCharCount} 字）", RectF(8f * density, 4f * density, w - closeW - 4f * density, h - 4f * density)))
                slots.add(Slot(ID_UNDO_DISMISS, "×", RectF(w - closeW, 0f, w, h)))
            }
            passwordMode -> {
                val btnW = 52f * density
                val rightStart = w - btnW * 2
                slots.add(Slot(ID_SHIELD, "隐私保护中 · 无联想", RectF(8f * density, 5f * density, rightStart - 6f * density, h - 5f * density)))
                slots.add(Slot(ID_SETTINGS, "设置", RectF(rightStart, 0f, rightStart + btnW, h)))
                slots.add(Slot(ID_HIDE, "收起", RectF(rightStart + btnW, 0f, w, h)))
            }
            else -> {
                val items = listOf(
                    ID_EMOJI to "表情",
                    ID_CLIP to "剪贴板",
                    ID_EDIT to "编辑",
                    ID_TRAD to if (traditionalMode) "繁" else "简",
                    ID_SETTINGS to "设置",
                    ID_HIDE to "▾"
                )
                val cellW = w / items.size
                items.forEachIndexed { i, (id, label) ->
                    slots.add(Slot(id, label, RectF(i * cellW, 0f, (i + 1) * cellW, h)))
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        bgPaint.color = palette.toolbarBg
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        dividerPaint.color = palette.divider
        canvas.drawLine(0f, h - dividerPaint.strokeWidth / 2f, w, h - dividerPaint.strokeWidth / 2f, dividerPaint)

        slots.forEachIndexed { index, slot ->
            val isPressed = index == pressedIndex && slot.id != ID_SHIELD
            when (slot.id) {
                ID_UNDO -> {
                    pillPaint.color = if (isPressed) palette.accentBg else palette.undoBg
                    val r = 8f * density
                    canvas.drawRoundRect(slot.rect, r, r, pillPaint)
                    boldPaint.textSize = 13f * density
                    boldPaint.color = if (isPressed) palette.accentText else palette.undoText
                    drawCenteredText(canvas, "↩  ${slot.label}", slot.rect, boldPaint)
                }
                ID_SHIELD -> {
                    pillPaint.color = palette.shieldBg
                    val r = 8f * density
                    canvas.drawRoundRect(slot.rect, r, r, pillPaint)
                    boldPaint.textSize = 12f * density
                    boldPaint.color = palette.shieldText
                    drawCenteredText(canvas, "🔒 ${slot.label}", slot.rect, boldPaint)
                }
                else -> {
                    if (isPressed) {
                        pillPaint.color = palette.keyPressedBg
                        tempRect.set(slot.rect.left + 4f * density, 5f * density, slot.rect.right - 4f * density, h - 5f * density)
                        canvas.drawRoundRect(tempRect, 8f * density, 8f * density, pillPaint)
                    } else if (slot.id == ID_TRAD && traditionalMode) {
                        pillPaint.color = palette.shieldBg
                        tempRect.set(slot.rect.left + 8f * density, 7f * density, slot.rect.right - 8f * density, h - 7f * density)
                        canvas.drawRoundRect(tempRect, 8f * density, 8f * density, pillPaint)
                    }
                    val paint = if (slot.id == ID_TRAD && traditionalMode) boldPaint else textPaint
                    paint.textSize = if (slot.id == ID_HIDE || slot.id == ID_UNDO_DISMISS) 18f * density else 13f * density
                    paint.color = when {
                        slot.id == ID_TRAD && traditionalMode -> palette.shieldText
                        else -> palette.keyText
                    }
                    drawCenteredText(canvas, slot.label, slot.rect, paint)
                }
            }
        }
    }

    private fun drawCenteredText(canvas: Canvas, text: String, rect: RectF, paint: Paint) {
        val fm = paint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, rect.centerX(), baseline, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedIndex = slots.indexOfFirst { it.rect.contains(event.x, event.y) }
                invalidate()
                return pressedIndex >= 0
            }
            MotionEvent.ACTION_MOVE -> {
                val now = slots.indexOfFirst { it.rect.contains(event.x, event.y) }
                if (now != pressedIndex) {
                    pressedIndex = now
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val target = slots.getOrNull(pressedIndex)
                pressedIndex = -1
                invalidate()
                if (target != null && target.rect.contains(event.x, event.y)) {
                    dispatchClick(target.id)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dispatchClick(id: String) {
        val l = listener ?: return
        when (id) {
            ID_EMOJI -> l.onEmojiClicked()
            ID_CLIP -> l.onClipboardClicked()
            ID_EDIT -> l.onEditPanelClicked()
            ID_TRAD -> l.onToggleTraditional()
            ID_SETTINGS -> l.onSettingsClicked()
            ID_HIDE -> l.onHideKeyboard()
            ID_UNDO -> l.onUndoDeleteClicked()
            ID_UNDO_DISMISS -> l.onDismissUndoClicked()
        }
    }

    private companion object {
        const val ID_EMOJI = "emoji"
        const val ID_CLIP = "clip"
        const val ID_EDIT = "edit"
        const val ID_TRAD = "trad"
        const val ID_SETTINGS = "settings"
        const val ID_HIDE = "hide"
        const val ID_UNDO = "undo"
        const val ID_UNDO_DISMISS = "undo_dismiss"
        const val ID_SHIELD = "shield"
    }
}
