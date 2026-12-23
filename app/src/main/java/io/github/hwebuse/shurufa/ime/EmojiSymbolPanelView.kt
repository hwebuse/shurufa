package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.KeyboardPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯本地 Unicode Emoji 与分类符号面板（零流量、固定与主键盘等高）。
 * 中间内容网格采用纯 Canvas 渲染与拖拽滚动，确保 Redmi Note 9 Pro 流畅不掉帧。
 */
class EmojiSymbolPanelView(context: Context) : LinearLayout(context) {

    enum class PanelTab { EMOJI, SYMBOL }

    interface Listener {
        fun onItemSelected(text: String, isEmoji: Boolean)
        fun onBackspaceTap()
        fun onReturnToKeyboard()
        fun onOpenMediaSearch()
        fun onHaptic(isFunctionKey: Boolean)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var isLandscape: Boolean = false

    private var activeTab: PanelTab = PanelTab.EMOJI
    private var activeCategoryId: String = "smileys"
    private var recentEmojis: List<String> = emptyList()

    private val categoryScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
    }
    private val categoryRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val gridView = SymbolGridCanvas(context)
    private val footer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val backBtn = makeFooterBtn("← 返回")
    private val emojiTabBtn = makeFooterBtn("Emoji")
    private val mediaTabBtn = makeFooterBtn("搜图")
    private val symbolTabBtn = makeFooterBtn("符号")
    private val backspaceBtn = makeFooterBtn("⌫")
    private var backspaceRepeat: Runnable? = null

    init {
        orientation = VERTICAL
        val pad = (6f * density).roundToInt()
        categoryRow.setPadding(pad, 0, pad, 0)
        categoryScroll.addView(categoryRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        footer.setPadding(pad, (4f * density).roundToInt(), pad, (4f * density).roundToInt())
        footer.addView(backBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(emojiTabBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(mediaTabBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(symbolTabBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(backspaceBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.9f))

        addView(categoryScroll, LayoutParams(LayoutParams.MATCH_PARENT, (34f * density).roundToInt()))
        addView(gridView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, (38f * density).roundToInt()))

        backBtn.setOnClickListener {
            listener?.onHaptic(true)
            listener?.onReturnToKeyboard()
        }
        emojiTabBtn.setOnClickListener {
            listener?.onHaptic(true)
            switchTab(PanelTab.EMOJI)
        }
        mediaTabBtn.setOnClickListener {
            listener?.onHaptic(true)
            listener?.onOpenMediaSearch()
        }
        symbolTabBtn.setOnClickListener {
            listener?.onHaptic(true)
            switchTab(PanelTab.SYMBOL)
        }
        backspaceBtn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    listener?.onHaptic(true)
                    listener?.onBackspaceTap()
                    val r = object : Runnable {
                        override fun run() {
                            listener?.onBackspaceTap()
                            mainHandler.postDelayed(this, 65L)
                        }
                    }
                    backspaceRepeat = r
                    mainHandler.postDelayed(r, 400L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    backspaceRepeat?.let(mainHandler::removeCallbacks)
                    backspaceRepeat = null
                    true
                }
                else -> false
            }
        }

        applyPalette(palette)
        rebuildCategories()
    }

    private fun makeFooterBtn(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        setBackgroundColor(palette.keyboardBg)
        categoryScroll.setBackgroundColor(palette.toolbarBg)
        footer.setBackgroundColor(palette.toolbarBg)
        gridView.applyPalette(palette)
        styleFooterButtons()
        rebuildCategories()
    }

    fun updateConfig(config: ImeConfig, isLandscape: Boolean) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.isLandscape = isLandscape
        if (heightChanged) requestLayout()
    }

    fun openTab(tab: PanelTab, recentEmojis: List<String>) {
        this.recentEmojis = recentEmojis
        switchTab(tab)
    }

    fun refreshRecentEmojis(recentEmojis: List<String>) {
        this.recentEmojis = recentEmojis
        if (activeTab == PanelTab.EMOJI && activeCategoryId == "recent") {
            gridView.setItems(recentEmojis, isEmoji = true)
        }
    }

    private fun switchTab(tab: PanelTab) {
        activeTab = tab
        activeCategoryId = if (tab == PanelTab.EMOJI) {
            if (recentEmojis.isNotEmpty()) "recent" else EmojiCatalog.EMOJI_CATEGORIES.first().id
        } else {
            EmojiCatalog.SYMBOL_CATEGORIES.first().id
        }
        styleFooterButtons()
        rebuildCategories()
    }

    private fun styleFooterButtons() {
        listOf(backBtn, mediaTabBtn, backspaceBtn).forEach { btn ->
            btn.setTextColor(palette.keyText)
            btn.background = GradientDrawable().apply {
                setColor(palette.funcKeyBg)
                cornerRadius = 6f * density
            }
        }
        emojiTabBtn.setTextColor(if (activeTab == PanelTab.EMOJI) palette.accentText else palette.keyText)
        emojiTabBtn.background = GradientDrawable().apply {
            setColor(if (activeTab == PanelTab.EMOJI) palette.accentBg else palette.funcKeyBg)
            cornerRadius = 6f * density
        }
        symbolTabBtn.setTextColor(if (activeTab == PanelTab.SYMBOL) palette.accentText else palette.keyText)
        symbolTabBtn.background = GradientDrawable().apply {
            setColor(if (activeTab == PanelTab.SYMBOL) palette.accentBg else palette.funcKeyBg)
            cornerRadius = 6f * density
        }
    }

    private fun currentCategories(): List<EmojiCatalog.Category> =
        if (activeTab == PanelTab.EMOJI) {
            buildList {
                if (recentEmojis.isNotEmpty()) {
                    add(EmojiCatalog.Category("recent", "最近", recentEmojis))
                }
                addAll(EmojiCatalog.EMOJI_CATEGORIES)
            }
        } else {
            EmojiCatalog.SYMBOL_CATEGORIES
        }

    private fun rebuildCategories() {
        categoryRow.removeAllViews()
        val cats = currentCategories()
        if (cats.none { it.id == activeCategoryId }) {
            activeCategoryId = cats.firstOrNull()?.id.orEmpty()
        }
        val activeCat = cats.firstOrNull { it.id == activeCategoryId }

        for (cat in cats) {
            val selected = cat.id == activeCategoryId
            val tv = TextView(context).apply {
                text = cat.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (selected) palette.accentBg else palette.hintText)
                val hp = (12f * density).roundToInt()
                setPadding(hp, 0, hp, 0)
                setOnClickListener {
                    activeCategoryId = cat.id
                    rebuildCategories()
                }
            }
            categoryRow.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }

        gridView.setItems(activeCat?.items.orEmpty(), isEmoji = activeTab == PanelTab.EMOJI)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val baseRowDp = if (isLandscape) 40f else 54f
        val scale = config.heightScalePercent / 100f
        val verticalPadDp = if (isLandscape) 6f else 10f
        val totalHeight = ((baseRowDp * 4f + verticalPadDp) * scale * density).roundToInt()
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(totalHeight, MeasureSpec.EXACTLY)
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        backspaceRepeat?.let(mainHandler::removeCallbacks)
        backspaceRepeat = null
    }

    private data class GridCell(val text: String, val rect: RectF)

    private inner class SymbolGridCanvas(ctx: Context) : android.view.View(ctx) {
        private var items: List<String> = emptyList()
        private var isEmojiMode = true
        private val cells = ArrayList<GridCell>()
        private var scrollYOffset = 0f
        private var contentHeight = 0f
        private var downY = 0f
        private var lastY = 0f
        private var dragging = false
        private var pressedIdx = -1

        private var gridPalette = KeyboardPalette.fromContext(ctx)
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }

        fun applyPalette(p: KeyboardPalette) {
            gridPalette = p
            invalidate()
        }

        fun setItems(list: List<String>, isEmoji: Boolean) {
            items = list
            isEmojiMode = isEmoji
            scrollYOffset = 0f
            layoutGrid()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            layoutGrid()
        }

        private fun layoutGrid() {
            cells.clear()
            val w = width.toFloat()
            if (w <= 0f || items.isEmpty()) {
                contentHeight = 0f
                return
            }
            val pad = 4f * density
            val cols = if (isEmojiMode) {
                if (isLandscape) 10 else 8
            } else {
                if (isLandscape) 9 else 7
            }
            val cellW = (w - pad * 2f) / cols
            val cellH = 44f * density

            items.forEachIndexed { i, sym ->
                val r = i / cols
                val c = i % cols
                val left = pad + c * cellW
                val top = pad + r * cellH
                cells.add(GridCell(sym, RectF(left, top, left + cellW, top + cellH)))
            }
            val rows = (items.size + cols - 1) / cols
            contentHeight = pad * 2f + rows * cellH
        }

        override fun onDraw(canvas: Canvas) {
            bgPaint.color = gridPalette.keyboardBg
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            canvas.save()
            canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
            canvas.translate(0f, -scrollYOffset)

            textPaint.color = gridPalette.keyText
            textPaint.textSize = if (isEmojiMode) 22f * density else 18f * density
            val fm = textPaint.fontMetrics

            cells.forEachIndexed { idx, cell ->
                val rect = cell.rect
                if (rect.bottom < scrollYOffset || rect.top > scrollYOffset + height) return@forEachIndexed
                if (idx == pressedIdx) {
                    pressPaint.color = gridPalette.keyPressedBg
                    canvas.drawRoundRect(
                        rect.left + 2f * density,
                        rect.top + 2f * density,
                        rect.right - 2f * density,
                        rect.bottom - 2f * density,
                        8f * density,
                        8f * density,
                        pressPaint
                    )
                }
                val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(cell.text, rect.centerX(), baseline, textPaint)
            }
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val maxScroll = max(0f, contentHeight - height)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.y
                    lastY = event.y
                    dragging = false
                    val adjY = event.y + scrollYOffset
                    pressedIdx = cells.indexOfFirst { it.rect.contains(event.x, adjY) }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(event.y - downY) > 8f * density) {
                        dragging = true
                        pressedIdx = -1
                    }
                    if (dragging && maxScroll > 0f) {
                        scrollYOffset = (scrollYOffset + (lastY - event.y)).coerceIn(0f, maxScroll)
                        invalidate()
                    }
                    lastY = event.y
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val idx = pressedIdx
                    pressedIdx = -1
                    invalidate()
                    if (!dragging && idx in cells.indices) {
                        val chosen = cells[idx].text
                        listener?.onHaptic(false)
                        listener?.onItemSelected(chosen, isEmojiMode)
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressedIdx = -1
                    dragging = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
