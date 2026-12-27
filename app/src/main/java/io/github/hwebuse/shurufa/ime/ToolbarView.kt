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
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.engine.Candidate
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.engine.PredictionItem
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 顶部工具条（恒定 42dp 原生 Canvas View，避免打字时高度跳动）：
 * - 空输入态：表情、剪贴板、编辑、简/繁、设置、收起
 * - 组词候选态：左侧组词编码（点击直出英文原码）+ 横向可滑候选词（带五笔反查小字、置顶圆点、长按菜单）+ 右侧展开/收起候选网格
 * - 退格快删撤销态：3 秒「撤销删除 (N字)」+ 取消
 * - 密码框熔断态：🔒 隐私保护中 · 无联想 + 设置 / 收起
 */
class ToolbarView(context: Context) : View(context) {

    interface Listener {
        fun onEmojiClicked()
        fun onClipboardClicked()
        fun onEditPanelClicked()
        fun onCycleInputMode()
        fun onToggleTraditional()
        fun onSettingsClicked()
        fun onHideKeyboard()
        fun onUndoDeleteClicked()
        fun onDismissUndoClicked()
        fun onRawComposingClicked()
        fun onCandidateSelected(candidate: Candidate)
        fun onCandidateLongPressed(candidate: Candidate)
        fun onToggleExpandCandidates()
        fun onPredictionSelected(item: PredictionItem)
        fun onPredictionLongPressed(item: PredictionItem)
        fun onDismissPredictions()
        fun onSearchSubmitClicked()
        fun onSearchCancelClicked()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var inputMode: InputMode = InputMode.MIXED
    private var traditionalMode: Boolean = false
    private var passwordMode: Boolean = false
    private var undoCharCount: Int = 0
    private var showWubiHint: Boolean = true
    private var expanded: Boolean = false
    private var rawComposing: String = ""
    private var displayComposing: String = ""
    private var candidates: List<Candidate> = emptyList()
    private var predictions: List<PredictionItem> = emptyList()
    private var searchInputActive: Boolean = false
    private var searchQueryText: String = ""

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.75f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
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
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Slot(val id: String, val label: String, val rect: RectF = RectF())
    private data class CandChip(val candidate: Candidate, val rect: RectF, val isFirst: Boolean)
    private data class PredChip(val item: PredictionItem, val rect: RectF)

    private val slots = mutableListOf<Slot>()
    private val candChips = mutableListOf<CandChip>()
    private val predChips = mutableListOf<PredChip>()
    private val rawCodeRect = RectF()
    private val expandBtnRect = RectF()
    private val candViewport = RectF()
    private val tempRect = RectF()

    private var scrollXOffset = 0f
    private var totalCandWidth = 0f
    private var pressedIndex = -1
    private var pressedCandidate: Candidate? = null
    private var pressedPrediction: PredictionItem? = null
    private var pressedRawCode = false
    private var pressedExpand = false
    private var downX = 0f
    private var lastX = 0f
    private var draggingCandidates = false
    private var longPressFired = false
    private var longPressRunnable: Runnable? = null

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        invalidate()
    }

    fun updateState(
        inputMode: InputMode = InputMode.MIXED,
        traditionalMode: Boolean,
        passwordMode: Boolean,
        undoCharCount: Int,
        rawComposing: String = "",
        displayComposing: String = "",
        candidates: List<Candidate> = emptyList(),
        predictions: List<PredictionItem> = emptyList(),
        showWubiHint: Boolean = true,
        expanded: Boolean = false,
        searchInputActive: Boolean = false,
        searchQueryText: String = ""
    ) {
        val composingChanged = this.rawComposing != rawComposing
        val predictionsChanged = this.predictions != predictions
        this.inputMode = inputMode
        this.traditionalMode = traditionalMode
        this.passwordMode = passwordMode
        this.undoCharCount = undoCharCount
        this.rawComposing = rawComposing
        this.displayComposing = displayComposing
        this.candidates = candidates
        this.predictions = predictions
        this.showWubiHint = showWubiHint
        this.expanded = expanded
        this.searchInputActive = searchInputActive
        this.searchQueryText = searchQueryText
        if (composingChanged || predictionsChanged) {
            scrollXOffset = 0f
        }
        rebuildLayout()
        invalidate()
    }

    private fun isCandidateMode(): Boolean =
        !passwordMode && rawComposing.isNotEmpty()

    private fun isPredictionMode(): Boolean =
        !passwordMode && !searchInputActive && rawComposing.isEmpty() && undoCharCount == 0 && predictions.isNotEmpty()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (42f * density).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayout()
    }

    private fun rebuildLayout() {
        slots.clear()
        candChips.clear()
        predChips.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        when {
            !passwordMode && undoCharCount > 0 && rawComposing.isEmpty() && !searchInputActive -> {
                val closeW = 48f * density
                slots.add(Slot(ID_UNDO, "撤销删除（${undoCharCount} 字）", RectF(8f * density, 5f * density, w - closeW - 4f * density, h - 5f * density)))
                slots.add(Slot(ID_UNDO_DISMISS, "×", RectF(w - closeW, 0f, w, h)))
            }
            !passwordMode && searchInputActive && rawComposing.isEmpty() -> {
                val cancelW = 44f * density
                val goW = 58f * density
                slots.add(Slot(ID_SEARCH_CANCEL, "×", RectF(4f * density, 4f * density, cancelW, h - 4f * density)))
                val label = if (searchQueryText.isEmpty()) "用键盘输入搜图词…" else "搜：$searchQueryText"
                slots.add(Slot(ID_SEARCH_BOX, label, RectF(cancelW + 4f * density, 5f * density, w - goW - 8f * density, h - 5f * density)))
                slots.add(Slot(ID_SEARCH_GO, "搜索", RectF(w - goW - 4f * density, 5f * density, w - 6f * density, h - 5f * density)))
            }
            passwordMode -> {
                val btnW = 52f * density
                val rightStart = w - btnW * 2
                slots.add(Slot(ID_SHIELD, "隐私保护中 · 无联想", RectF(8f * density, 6f * density, rightStart - 6f * density, h - 6f * density)))
                slots.add(Slot(ID_SETTINGS, "设置", RectF(rightStart, 0f, rightStart + btnW, h)))
                slots.add(Slot(ID_HIDE, "收起", RectF(rightStart + btnW, 0f, w, h)))
            }
            isCandidateMode() -> {
                val expandW = 38f * density
                expandBtnRect.set(w - expandW, 0f, w, h)

                measurePaint.textSize = 12f * density
                val codeTextW = measurePaint.measureText(displayComposing)
                val rawW = (codeTextW + 18f * density).coerceIn(44f * density, w * 0.30f)
                rawCodeRect.set(4f * density, 6f * density, 4f * density + rawW, h - 6f * density)

                candViewport.set(rawCodeRect.right + 4f * density, 0f, expandBtnRect.left - 2f * density, h)

                var cursorX = 0f
                val gap = 6f * density
                candidates.forEachIndexed { idx, c ->
                    measurePaint.textSize = 16f * density
                    val wordW = measurePaint.measureText(c.displayWord)
                    val suffixW = if (!c.wubiSuffix.isNullOrEmpty()) {
                        measurePaint.textSize = 11f * density
                        measurePaint.measureText(c.wubiSuffix) + 1.5f * density
                    } else 0f
                    val hintW = if (c.wubiSuffix.isNullOrEmpty() && showWubiHint && !c.wubiHint.isNullOrEmpty()) {
                        measurePaint.textSize = 9.5f * density
                        measurePaint.measureText(c.wubiHint)
                    } else 0f
                    val chipW = max(wordW + suffixW, hintW) + 18f * density
                    candChips.add(
                        CandChip(
                            candidate = c,
                            rect = RectF(cursorX, 3f * density, cursorX + chipW, h - 3f * density),
                            isFirst = idx == 0
                        )
                    )
                    cursorX += chipW + gap
                }
                totalCandWidth = cursorX
                val maxScroll = max(0f, totalCandWidth - candViewport.width())
                scrollXOffset = scrollXOffset.coerceIn(0f, maxScroll)
            }
            isPredictionMode() -> {
                val closeW = 42f * density
                expandBtnRect.set(w - closeW, 0f, w, h)
                candViewport.set(4f * density, 0f, expandBtnRect.left - 2f * density, h)
                rawCodeRect.setEmpty()

                var cursorX = 2f * density
                val gap = 6f * density
                predictions.forEach { item ->
                    measurePaint.textSize = 16f * density
                    val wordW = measurePaint.measureText(item.display)
                    val chipW = max(wordW + 22f * density, 40f * density)
                    predChips.add(PredChip(item, RectF(cursorX, 3f * density, cursorX + chipW, h - 3f * density)))
                    cursorX += chipW + gap
                }
                totalCandWidth = cursorX
                val maxScroll = max(0f, totalCandWidth - candViewport.width())
                scrollXOffset = scrollXOffset.coerceIn(0f, maxScroll)
            }
            else -> {
                val modeShort = when (inputMode) {
                    InputMode.MIXED -> "混"
                    InputMode.WUBI -> "五"
                    InputMode.PINYIN -> "拼"
                }
                val items = listOf(
                    ID_EMOJI to "表情",
                    ID_CLIP to "剪贴",
                    ID_EDIT to "编辑",
                    ID_MODE to modeShort,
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

        if (isCandidateMode()) {
            drawCandidateBar(canvas, h)
            return
        }
        if (isPredictionMode()) {
            drawPredictionBar(canvas, h)
            return
        }

        slots.forEachIndexed { index, slot ->
            val isPressed = index == pressedIndex && slot.id != ID_SHIELD
            when (slot.id) {
                ID_UNDO -> {
                    pillPaint.color = if (isPressed) palette.accentBg else palette.undoBg
                    canvas.drawRoundRect(slot.rect, 8f * density, 8f * density, pillPaint)
                    boldPaint.textSize = 13f * density
                    boldPaint.color = if (isPressed) palette.accentText else palette.undoText
                    drawCenteredText(canvas, "↩  ${slot.label}", slot.rect.centerX(), slot.rect.centerY(), boldPaint)
                }
                ID_SHIELD -> {
                    pillPaint.color = palette.shieldBg
                    canvas.drawRoundRect(slot.rect, 8f * density, 8f * density, pillPaint)
                    boldPaint.textSize = 12f * density
                    boldPaint.color = palette.shieldText
                    drawCenteredText(canvas, "🔒 ${slot.label}", slot.rect.centerX(), slot.rect.centerY(), boldPaint)
                }
                ID_SEARCH_BOX -> {
                    pillPaint.color = palette.keyBg
                    canvas.drawRoundRect(slot.rect, 8f * density, 8f * density, pillPaint)
                    textPaint.textSize = 13f * density
                    textPaint.color = if (searchQueryText.isEmpty()) palette.hintText else palette.keyText
                    drawCenteredText(canvas, slot.label, slot.rect.centerX(), slot.rect.centerY(), textPaint)
                }
                ID_SEARCH_GO -> {
                    pillPaint.color = if (isPressed) palette.accentPressedBg else palette.accentBg
                    canvas.drawRoundRect(slot.rect, 8f * density, 8f * density, pillPaint)
                    boldPaint.textSize = 12.5f * density
                    boldPaint.color = palette.accentText
                    drawCenteredText(canvas, slot.label, slot.rect.centerX(), slot.rect.centerY(), boldPaint)
                }
                ID_EMOJI, ID_CLIP, ID_EDIT, ID_SETTINGS, ID_HIDE -> {
                    if (isPressed) {
                        pillPaint.color = palette.keyPressedBg
                        tempRect.set(slot.rect.left + 4f * density, 5f * density, slot.rect.right - 4f * density, h - 5f * density)
                        canvas.drawRoundRect(tempRect, 8f * density, 8f * density, pillPaint)
                    }
                    iconPaint.color = palette.keyText
                    when (slot.id) {
                        ID_EMOJI -> CanvasIcons.drawSmiley(canvas, slot.rect.centerX(), slot.rect.centerY(), 9.2f * density, iconPaint)
                        ID_CLIP -> CanvasIcons.drawClipboard(canvas, slot.rect.centerX(), slot.rect.centerY(), 17.5f * density, iconPaint)
                        ID_EDIT -> CanvasIcons.drawCursorEdit(canvas, slot.rect.centerX(), slot.rect.centerY(), 17.5f * density, iconPaint)
                        ID_SETTINGS -> CanvasIcons.drawGear(canvas, slot.rect.centerX(), slot.rect.centerY(), 8.8f * density, iconPaint)
                        ID_HIDE -> CanvasIcons.drawChevronDown(canvas, slot.rect.centerX(), slot.rect.centerY(), 16f * density, iconPaint)
                    }
                }
                else -> {
                    if (isPressed) {
                        pillPaint.color = palette.keyPressedBg
                        tempRect.set(slot.rect.left + 4f * density, 5f * density, slot.rect.right - 4f * density, h - 5f * density)
                        canvas.drawRoundRect(tempRect, 8f * density, 8f * density, pillPaint)
                    } else if (slot.id == ID_TRAD && traditionalMode || slot.id == ID_MODE) {
                        pillPaint.color = palette.shieldBg
                        tempRect.set(slot.rect.left + 6f * density, 8f * density, slot.rect.right - 6f * density, h - 8f * density)
                        canvas.drawRoundRect(tempRect, 8f * density, 8f * density, pillPaint)
                    }
                    val highlight = (slot.id == ID_TRAD && traditionalMode) || slot.id == ID_MODE
                    val paint = if (highlight) boldPaint else textPaint
                    paint.textSize = if (slot.id == ID_UNDO_DISMISS || slot.id == ID_SEARCH_CANCEL) 18f * density else 12.5f * density
                    paint.color = if (highlight) palette.shieldText else palette.keyText
                    drawCenteredText(canvas, slot.label, slot.rect.centerX(), slot.rect.centerY(), paint)
                }
            }
        }
    }

    private fun drawCandidateBar(canvas: Canvas, h: Float) {
        // 1. 左侧组词编码胶囊（点击可直接上屏英文原码）
        pillPaint.color = if (pressedRawCode) palette.keyPressedBg else palette.shieldBg
        canvas.drawRoundRect(rawCodeRect, 6f * density, 6f * density, pillPaint)
        boldPaint.textSize = 11.5f * density
        boldPaint.color = palette.shieldText
        val codeToShow = if (displayComposing.length > 10) "…" + displayComposing.takeLast(9) else displayComposing
        drawCenteredText(canvas, codeToShow, rawCodeRect.centerX(), rawCodeRect.centerY(), boldPaint)

        // 2. 横向可滚动候选词列表
        canvas.save()
        canvas.clipRect(candViewport)
        canvas.translate(candViewport.left - scrollXOffset, 0f)

        for (chip in candChips) {
            val rect = chip.rect
            val screenLeft = candViewport.left + rect.left - scrollXOffset
            val screenRight = candViewport.left + rect.right - scrollXOffset
            if (screenRight < candViewport.left || screenLeft > candViewport.right) continue

            val isPressed = pressedCandidate === chip.candidate
            if (isPressed) {
                pillPaint.color = palette.keyPressedBg
                canvas.drawRoundRect(rect, 7f * density, 7f * density, pillPaint)
            } else if (chip.isFirst) {
                pillPaint.color = palette.keyBg
                canvas.drawRoundRect(rect, 7f * density, 7f * density, pillPaint)
            }

            if (chip.candidate.pinned) {
                pinPaint.color = palette.accentBg
                canvas.drawCircle(rect.left + 6f * density, rect.top + 6f * density, 2.2f * density, pinPaint)
            }

            val suffix = chip.candidate.wubiSuffix
            val hasSuffix = !suffix.isNullOrEmpty()
            val hasHint = !hasSuffix && showWubiHint && !chip.candidate.wubiHint.isNullOrEmpty()
            val paint = if (chip.isFirst) boldPaint else textPaint
            paint.textSize = 16f * density
            paint.color = if (chip.isFirst) palette.accentBg else palette.keyText
            val cy = if (hasHint) rect.centerY() - 5f * density else rect.centerY()

            if (hasSuffix) {
                val wordW = paint.measureText(chip.candidate.displayWord)
                hintPaint.color = palette.hintText
                hintPaint.textSize = 11f * density
                val sufW = hintPaint.measureText(suffix!!)
                val totalW = wordW + 1.5f * density + sufW
                val startX = rect.centerX() - totalW / 2f
                val fm = paint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                val oldAlign = paint.textAlign
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(chip.candidate.displayWord, startX, baseline, paint)
                paint.textAlign = oldAlign

                val oldHintAlign = hintPaint.textAlign
                hintPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(suffix, startX + wordW + 1.5f * density, baseline, hintPaint)
                hintPaint.textAlign = oldHintAlign
            } else {
                drawCenteredText(canvas, chip.candidate.displayWord, rect.centerX(), cy, paint)
            }

            if (hasHint) {
                hintPaint.color = palette.hintText
                hintPaint.textSize = 9f * density
                val fmH = hintPaint.fontMetrics
                canvas.drawText(
                    chip.candidate.wubiHint!!,
                    rect.centerX(),
                    rect.bottom - 3f * density - fmH.descent,
                    hintPaint
                )
            }
        }
        canvas.restore()

        // 3. 右侧展开/收起按钮
        if (pressedExpand) {
            pillPaint.color = palette.keyPressedBg
            tempRect.set(expandBtnRect.left + 2f * density, 6f * density, expandBtnRect.right - 2f * density, h - 6f * density)
            canvas.drawRoundRect(tempRect, 6f * density, 6f * density, pillPaint)
        }
        dividerPaint.color = palette.divider
        canvas.drawLine(expandBtnRect.left, 8f * density, expandBtnRect.left, h - 8f * density, dividerPaint)
        textPaint.textSize = 17f * density
        textPaint.color = palette.keyText
        drawCenteredText(canvas, if (expanded) "▴" else "▾", expandBtnRect.centerX(), expandBtnRect.centerY(), textPaint)
    }

    private fun drawPredictionBar(canvas: Canvas, h: Float) {
        canvas.save()
        canvas.clipRect(candViewport)
        canvas.translate(candViewport.left - scrollXOffset, 0f)
        for (chip in predChips) {
            val rect = chip.rect
            val screenLeft = candViewport.left + rect.left - scrollXOffset
            val screenRight = candViewport.left + rect.right - scrollXOffset
            if (screenRight < candViewport.left || screenLeft > candViewport.right) continue

            if (pressedPrediction === chip.item) {
                pillPaint.color = palette.keyPressedBg
                canvas.drawRoundRect(rect, 7f * density, 7f * density, pillPaint)
            }
            textPaint.textSize = 16f * density
            textPaint.color = palette.keyText
            drawCenteredText(canvas, chip.item.display, rect.centerX(), rect.centerY(), textPaint)
        }
        canvas.restore()

        if (pressedExpand) {
            pillPaint.color = palette.keyPressedBg
            tempRect.set(expandBtnRect.left + 2f * density, 6f * density, expandBtnRect.right - 2f * density, h - 6f * density)
            canvas.drawRoundRect(tempRect, 6f * density, 6f * density, pillPaint)
        }
        dividerPaint.color = palette.divider
        canvas.drawLine(expandBtnRect.left, 8f * density, expandBtnRect.left, h - 8f * density, dividerPaint)
        textPaint.textSize = 18f * density
        textPaint.color = palette.hintText
        drawCenteredText(canvas, "×", expandBtnRect.centerX(), expandBtnRect.centerY(), textPaint)
    }

    private fun drawCenteredText(canvas: Canvas, text: String, cx: Float, cy: Float, paint: Paint) {
        val fm = paint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, cx, baseline, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isCandidateMode()) {
            return handleCandidateTouch(event)
        }
        if (isPredictionMode()) {
            return handlePredictionTouch(event)
        }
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

    private fun handleCandidateTouch(event: MotionEvent): Boolean {
        val maxScroll = max(0f, totalCandWidth - candViewport.width())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                lastX = event.x
                draggingCandidates = false
                longPressFired = false
                pressedRawCode = rawCodeRect.contains(event.x, event.y)
                pressedExpand = expandBtnRect.contains(event.x, event.y)
                pressedCandidate = null

                if (!pressedRawCode && !pressedExpand && candViewport.contains(event.x, event.y)) {
                    val localX = event.x - candViewport.left + scrollXOffset
                    pressedCandidate = candChips.firstOrNull { localX >= it.rect.left && localX <= it.rect.right }?.candidate
                    pressedCandidate?.let { cand ->
                        val r = Runnable {
                            if (!draggingCandidates) {
                                longPressFired = true
                                listener?.onCandidateLongPressed(cand)
                            }
                        }
                        longPressRunnable = r
                        mainHandler.postDelayed(r, 450L)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedRawCode || pressedExpand) return true
                val dxTotal = event.x - downX
                if (!draggingCandidates && abs(dxTotal) > 8f * density) {
                    draggingCandidates = true
                    longPressRunnable?.let(mainHandler::removeCallbacks)
                    longPressRunnable = null
                    pressedCandidate = null
                }
                if (draggingCandidates && maxScroll > 0f) {
                    val dx = lastX - event.x
                    scrollXOffset = (scrollXOffset + dx).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastX = event.x
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                val rawHit = pressedRawCode
                val expandHit = pressedExpand
                val candHit = pressedCandidate
                val dragged = draggingCandidates
                val longPressed = longPressFired
                pressedRawCode = false
                pressedExpand = false
                pressedCandidate = null
                draggingCandidates = false
                invalidate()

                when {
                    rawHit && rawCodeRect.contains(event.x, event.y) -> listener?.onRawComposingClicked()
                    expandHit && expandBtnRect.contains(event.x, event.y) -> listener?.onToggleExpandCandidates()
                    !dragged && !longPressed && candHit != null -> listener?.onCandidateSelected(candHit)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                pressedRawCode = false
                pressedExpand = false
                pressedCandidate = null
                draggingCandidates = false
                invalidate()
                return true
            }
        }
        return true
    }

    private fun handlePredictionTouch(event: MotionEvent): Boolean {
        val maxScroll = max(0f, totalCandWidth - candViewport.width())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                lastX = event.x
                draggingCandidates = false
                longPressFired = false
                pressedExpand = expandBtnRect.contains(event.x, event.y)
                pressedPrediction = null
                if (!pressedExpand && candViewport.contains(event.x, event.y)) {
                    val localX = event.x - candViewport.left + scrollXOffset
                    pressedPrediction = predChips.firstOrNull { localX >= it.rect.left && localX <= it.rect.right }?.item
                    pressedPrediction?.let { pred ->
                        val r = Runnable {
                            if (!draggingCandidates) {
                                longPressFired = true
                                listener?.onPredictionLongPressed(pred)
                            }
                        }
                        longPressRunnable = r
                        mainHandler.postDelayed(r, 480L)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedExpand) return true
                val dxTotal = event.x - downX
                if (!draggingCandidates && abs(dxTotal) > 8f * density) {
                    draggingCandidates = true
                    longPressRunnable?.let(mainHandler::removeCallbacks)
                    longPressRunnable = null
                    pressedPrediction = null
                }
                if (draggingCandidates && maxScroll > 0f) {
                    val dx = lastX - event.x
                    scrollXOffset = (scrollXOffset + dx).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastX = event.x
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                val closeHit = pressedExpand
                val predHit = pressedPrediction
                val dragged = draggingCandidates
                val longPressed = longPressFired
                pressedExpand = false
                pressedPrediction = null
                draggingCandidates = false
                invalidate()
                when {
                    closeHit && expandBtnRect.contains(event.x, event.y) -> listener?.onDismissPredictions()
                    !dragged && !longPressed && predHit != null -> listener?.onPredictionSelected(predHit)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let(mainHandler::removeCallbacks)
                longPressRunnable = null
                pressedExpand = false
                pressedPrediction = null
                draggingCandidates = false
                invalidate()
                return true
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        longPressRunnable?.let(mainHandler::removeCallbacks)
        longPressRunnable = null
    }

    private fun dispatchClick(id: String) {
        val l = listener ?: return
        when (id) {
            ID_EMOJI -> l.onEmojiClicked()
            ID_CLIP -> l.onClipboardClicked()
            ID_EDIT -> l.onEditPanelClicked()
            ID_MODE -> l.onCycleInputMode()
            ID_TRAD -> l.onToggleTraditional()
            ID_SETTINGS -> l.onSettingsClicked()
            ID_HIDE -> l.onHideKeyboard()
            ID_UNDO -> l.onUndoDeleteClicked()
            ID_UNDO_DISMISS -> l.onDismissUndoClicked()
            ID_SEARCH_GO -> l.onSearchSubmitClicked()
            ID_SEARCH_CANCEL -> l.onSearchCancelClicked()
        }
    }

    private companion object {
        const val ID_EMOJI = "emoji"
        const val ID_CLIP = "clip"
        const val ID_EDIT = "edit"
        const val ID_MODE = "mode"
        const val ID_TRAD = "trad"
        const val ID_SETTINGS = "settings"
        const val ID_HIDE = "hide"
        const val ID_UNDO = "undo"
        const val ID_UNDO_DISMISS = "undo_dismiss"
        const val ID_SHIELD = "shield"
        const val ID_SEARCH_BOX = "search_box"
        const val ID_SEARCH_GO = "search_go"
        const val ID_SEARCH_CANCEL = "search_cancel"
    }
}
