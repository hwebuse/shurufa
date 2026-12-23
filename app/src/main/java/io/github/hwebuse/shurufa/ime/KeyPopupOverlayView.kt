package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import io.github.hwebuse.shurufa.config.KeyboardPalette

/**
 * 窗口内轻量级按键气泡浮层（零 WindowManager 弹窗开销，杜绝 MIUI 窗口泄漏与闪退）。
 */
class KeyPopupOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)

    private var visible = false
    private var text: String = ""
    private var highlighted = false
    private val bubbleRect = RectF()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 防御性约束：非 EXACTLY 模式下不自行撑大父容器高度
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(widthMeasureSpec)
        } else 0
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else 0
        setMeasuredDimension(w, h)
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    /**
     * @param anchorCenterX 按键中心相对于本 Overlay 的 X 坐标
     * @param anchorTopY 按键顶部相对于本 Overlay 的 Y 坐标
     */
    fun show(anchorCenterX: Float, anchorTopY: Float, label: String, accentHighlight: Boolean) {
        if (label.isEmpty() || width <= 0 || height <= 0) return
        val bw = 52f * density
        val bh = 54f * density
        val gap = 6f * density

        val left = (anchorCenterX - bw / 2f).coerceIn(4f * density, (width - bw - 4f * density).coerceAtLeast(4f * density))
        val top = (anchorTopY - bh - gap).coerceAtLeast(2f * density)

        bubbleRect.set(left, top, left + bw, top + bh)
        text = label
        highlighted = accentHighlight
        visible = true
        invalidate()
    }

    fun hide() {
        if (!visible) return
        visible = false
        text = ""
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible || text.isEmpty()) return
        val radius = 12f * density

        shadowPaint.color = palette.keyShadow
        canvas.drawRoundRect(
            bubbleRect.left,
            bubbleRect.top + 2f * density,
            bubbleRect.right,
            bubbleRect.bottom + 3f * density,
            radius,
            radius,
            shadowPaint
        )

        bgPaint.color = if (highlighted) palette.accentBg else palette.popupBg
        canvas.drawRoundRect(bubbleRect, radius, radius, bgPaint)

        borderPaint.color = if (highlighted) palette.accentBg else palette.popupBorder
        canvas.drawRoundRect(bubbleRect, radius, radius, borderPaint)

        textPaint.color = if (highlighted) palette.accentText else palette.keyText
        textPaint.textSize = if (text.length > 1) 20f * density else 24f * density
        val fm = textPaint.fontMetrics
        val baseline = bubbleRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, bubbleRect.centerX(), baseline, textPaint)
    }
}
