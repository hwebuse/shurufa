package io.github.hwebuse.shurufa.ime

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * 轻量级纯 Canvas 几何矢量图标绘制助手（统一描边与圆角风格，杜绝 MIUI 字体基线偏移）。
 */
object CanvasIcons {

    private val tempRect = RectF()
    private val tempPath = Path()

    fun drawSmiley(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(cx, cy, radius, paint)

        // 眼睛
        val eyeOffsetX = radius * 0.34f
        val eyeOffsetY = radius * 0.22f
        val eyeR = (radius * 0.11f).coerceAtLeast(1.2f)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx - eyeOffsetX, cy - eyeOffsetY, eyeR, paint)
        canvas.drawCircle(cx + eyeOffsetX, cy - eyeOffsetY, eyeR, paint)

        // 微笑弧线
        paint.style = Paint.Style.STROKE
        val mr = radius * 0.50f
        tempRect.set(cx - mr, cy - mr * 0.65f, cx + mr, cy + mr * 0.95f)
        canvas.drawArc(tempRect, 20f, 140f, false, paint)

        paint.style = oldStyle
        paint.strokeCap = oldCap
    }

    fun drawClipboard(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val oldStyle = paint.style
        paint.style = Paint.Style.STROKE
        val w = size * 0.72f
        val h = size * 0.88f
        tempRect.set(cx - w / 2f, cy - h / 2f + size * 0.08f, cx + w / 2f, cy + h / 2f)
        canvas.drawRoundRect(tempRect, size * 0.12f, size * 0.12f, paint)

        // 顶部夹子
        val cw = size * 0.36f
        val ch = size * 0.22f
        tempRect.set(cx - cw / 2f, cy - h / 2f - size * 0.04f, cx + cw / 2f, cy - h / 2f + ch)
        canvas.drawRoundRect(tempRect, size * 0.08f, size * 0.08f, paint)

        // 两条文本示意线
        val lx1 = cx - w * 0.24f
        val lx2 = cx + w * 0.24f
        canvas.drawLine(lx1, cy + size * 0.04f, lx2, cy + size * 0.04f, paint)
        canvas.drawLine(lx1, cy + size * 0.22f, cx + w * 0.08f, cy + size * 0.22f, paint)
        paint.style = oldStyle
    }

    fun drawCursorEdit(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        val oldJoin = paint.strokeJoin
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        // 中央竖向 I 型光标
        val halfH = size * 0.42f
        canvas.drawLine(cx, cy - halfH, cx, cy + halfH, paint)
        canvas.drawLine(cx - size * 0.13f, cy - halfH, cx + size * 0.13f, cy - halfH, paint)
        canvas.drawLine(cx - size * 0.13f, cy + halfH, cx + size * 0.13f, cy + halfH, paint)

        // 左右双向微调箭头
        val arrowOut = size * 0.48f
        val arrowTip = size * 0.22f
        val ah = size * 0.16f
        tempPath.reset()
        tempPath.moveTo(cx - arrowTip, cy - ah)
        tempPath.lineTo(cx - arrowOut, cy)
        tempPath.lineTo(cx - arrowTip, cy + ah)
        tempPath.moveTo(cx + arrowTip, cy - ah)
        tempPath.lineTo(cx + arrowOut, cy)
        tempPath.lineTo(cx + arrowTip, cy + ah)
        canvas.drawPath(tempPath, paint)

        paint.style = oldStyle
        paint.strokeCap = oldCap
        paint.strokeJoin = oldJoin
    }

    fun drawGear(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND

        canvas.drawCircle(cx, cy, radius * 0.66f, paint)
        canvas.drawCircle(cx, cy, radius * 0.28f, paint)

        for (i in 0 until 8) {
            val angle = i * Math.PI / 4.0
            val c = cos(angle).toFloat()
            val s = sin(angle).toFloat()
            canvas.drawLine(
                cx + c * radius * 0.68f,
                cy + s * radius * 0.68f,
                cx + c * radius * 0.98f,
                cy + s * radius * 0.98f,
                paint
            )
        }

        paint.style = oldStyle
        paint.strokeCap = oldCap
    }

    fun drawChevronDown(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        val oldJoin = paint.strokeJoin
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        val w = size * 0.42f
        val h = size * 0.22f
        tempPath.reset()
        tempPath.moveTo(cx - w, cy - h)
        tempPath.lineTo(cx, cy + h)
        tempPath.lineTo(cx + w, cy - h)
        canvas.drawPath(tempPath, paint)

        paint.style = oldStyle
        paint.strokeCap = oldCap
        paint.strokeJoin = oldJoin
    }

    fun drawShift(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint, filled: Boolean, capsBar: Boolean) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        val oldJoin = paint.strokeJoin
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        val yShift = if (capsBar) -size * 0.10f else 0f
        tempPath.reset()
        tempPath.moveTo(cx, cy - size * 0.44f + yShift)
        tempPath.lineTo(cx + size * 0.44f, cy + size * 0.02f + yShift)
        tempPath.lineTo(cx + size * 0.18f, cy + size * 0.02f + yShift)
        tempPath.lineTo(cx + size * 0.18f, cy + size * 0.36f + yShift)
        tempPath.lineTo(cx - size * 0.18f, cy + size * 0.36f + yShift)
        tempPath.lineTo(cx - size * 0.18f, cy + size * 0.02f + yShift)
        tempPath.lineTo(cx - size * 0.44f, cy + size * 0.02f + yShift)
        tempPath.close()

        paint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(tempPath, paint)

        if (capsBar) {
            paint.style = Paint.Style.STROKE
            val barY = cy + size * 0.44f
            canvas.drawLine(cx - size * 0.22f, barY, cx + size * 0.22f, barY, paint)
        }

        paint.style = oldStyle
        paint.strokeCap = oldCap
        paint.strokeJoin = oldJoin
    }

    fun drawBackspace(canvas: Canvas, cx: Float, cy: Float, size: Float, paint: Paint) {
        val oldStyle = paint.style
        val oldCap = paint.strokeCap
        val oldJoin = paint.strokeJoin
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND

        val left = cx - size * 0.56f
        val right = cx + size * 0.50f
        val top = cy - size * 0.35f
        val bottom = cy + size * 0.35f
        val notchX = cx - size * 0.24f

        tempPath.reset()
        tempPath.moveTo(left, cy)
        tempPath.lineTo(notchX, top)
        tempPath.lineTo(right, top)
        tempPath.lineTo(right, bottom)
        tempPath.lineTo(notchX, bottom)
        tempPath.close()
        canvas.drawPath(tempPath, paint)

        val xCx = (notchX + right) / 2f
        val xr = size * 0.16f
        canvas.drawLine(xCx - xr, cy - xr, xCx + xr, cy + xr, paint)
        canvas.drawLine(xCx + xr, cy - xr, xCx - xr, cy + xr, paint)

        paint.style = oldStyle
        paint.strokeCap = oldCap
        paint.strokeJoin = oldJoin
    }
}
