package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import coil.request.Disposable
import coil.request.ImageRequest
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.media.ApihzMediaProvider
import io.github.hwebuse.shurufa.media.ChineseBqbProvider
import io.github.hwebuse.shurufa.media.CustomMediaProvider
import io.github.hwebuse.shurufa.media.MediaItem
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import kotlin.math.roundToInt

/**
 * 表情包 / 动图搜索与收藏面板（固定与主键盘等高）：
 * - 严格使用 ShurufaHttpClient.imageLoader（共享域名白名单与审计日志）
 * - 点击搜索条回到 26 键进入「搜图词输入态」，直接复用五拼混输打中文关键词
 * - 点击缩略图走三级上屏策略；长按弹出分享 / 保存相册 / 收藏菜单
 */
class MediaSearchPanelView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onStartSearchInput()
        fun onSourceSelected(sourceId: String)
        fun onHotTagClicked(tag: String)
        fun onRefreshIndexClicked()
        fun onMediaClicked(item: MediaItem)
        fun onMediaLongPressed(item: MediaItem)
        fun onSwitchToEmoji()
        fun onSwitchToSymbols()
        fun onReturnToKeyboard()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var isLandscape: Boolean = false
    private var activeSourceId: String = SOURCE_FAV
    private var currentKeyword: String = ""
    private var statusMessage: String = "点击上方搜索框，或选快捷热词发起搜索（仅手动触发联网）"
    private var currentItems: List<MediaItem> = emptyList()
    private val activeDisposables = ArrayList<Disposable>()

    private val searchBar = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val searchBtn = TextView(context).apply {
        text = "🔍 输入关键词搜表情…"
        gravity = Gravity.CENTER_VERTICAL
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val refreshBtn = TextView(context).apply {
        text = "刷新"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Typeface.DEFAULT_BOLD
    }

    private val sourceScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
    }
    private val sourceRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val hotScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
    }
    private val hotRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val gridScroll = ScrollView(context)
    private val gridContainer = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    private val footer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val backBtn = makeFooterBtn("← 返回")
    private val emojiBtn = makeFooterBtn("Emoji")
    private val mediaBtn = makeFooterBtn("搜图")
    private val symbolBtn = makeFooterBtn("符号")

    private val hotTags = listOf("猫", "熊猫", "开心", "笑", "狗", "晚安", "谢谢", "无语", "抱抱", "赞", "害羞", "摸鱼")

    init {
        orientation = VERTICAL
        val pad = (6f * density).roundToInt()
        searchBar.setPadding(pad, (4f * density).roundToInt(), pad, (3f * density).roundToInt())
        searchBtn.setPadding((10f * density).roundToInt(), 0, (10f * density).roundToInt(), 0)
        searchBar.addView(searchBtn, LayoutParams(0, (30f * density).roundToInt(), 1f).apply {
            marginEnd = (5f * density).roundToInt()
        })
        refreshBtn.setPadding((10f * density).roundToInt(), 0, (10f * density).roundToInt(), 0)
        searchBar.addView(refreshBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (30f * density).roundToInt()))

        sourceRow.setPadding(pad, 0, pad, 0)
        sourceScroll.addView(sourceRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        hotRow.setPadding(pad, 0, pad, 0)
        hotScroll.addView(hotRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

        gridContainer.setPadding(pad, (4f * density).roundToInt(), pad, (4f * density).roundToInt())
        gridScroll.addView(gridContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        footer.setPadding(pad, (4f * density).roundToInt(), pad, (4f * density).roundToInt())
        footer.addView(backBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(emojiBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(mediaBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (4f * density).roundToInt() })
        footer.addView(symbolBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        addView(searchBar, LayoutParams(LayoutParams.MATCH_PARENT, (38f * density).roundToInt()))
        addView(sourceScroll, LayoutParams(LayoutParams.MATCH_PARENT, (28f * density).roundToInt()))
        addView(hotScroll, LayoutParams(LayoutParams.MATCH_PARENT, (28f * density).roundToInt()))
        addView(gridScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, (36f * density).roundToInt()))

        searchBtn.setOnClickListener { listener?.onStartSearchInput() }
        refreshBtn.setOnClickListener { listener?.onRefreshIndexClicked() }
        backBtn.setOnClickListener { listener?.onReturnToKeyboard() }
        emojiBtn.setOnClickListener { listener?.onSwitchToEmoji() }
        symbolBtn.setOnClickListener { listener?.onSwitchToSymbols() }

        buildHotTags()
        applyPalette(palette)
    }

    private fun makeFooterBtn(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        setBackgroundColor(palette.keyboardBg)
        searchBar.setBackgroundColor(palette.toolbarBg)
        sourceScroll.setBackgroundColor(palette.toolbarBg)
        hotScroll.setBackgroundColor(palette.keyboardBg)
        footer.setBackgroundColor(palette.toolbarBg)

        searchBtn.setTextColor(if (currentKeyword.isEmpty()) palette.hintText else palette.keyText)
        searchBtn.background = GradientDrawable().apply {
            setColor(palette.keyBg)
            cornerRadius = 8f * density
        }
        refreshBtn.setTextColor(palette.keyText)
        refreshBtn.background = GradientDrawable().apply {
            setColor(palette.funcKeyBg)
            cornerRadius = 6f * density
        }
        listOf(backBtn, emojiBtn, symbolBtn).forEach {
            it.setTextColor(palette.keyText)
            it.background = GradientDrawable().apply {
                setColor(palette.funcKeyBg)
                cornerRadius = 6f * density
            }
        }
        mediaBtn.setTextColor(palette.accentText)
        mediaBtn.background = GradientDrawable().apply {
            setColor(palette.accentBg)
            cornerRadius = 6f * density
        }
        rebuildSourceChips()
        buildHotTags()
        rebuildGrid()
    }

    fun updateConfig(config: ImeConfig, isLandscape: Boolean) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.isLandscape = isLandscape
        rebuildSourceChips()
        if (heightChanged) requestLayout()
    }

    fun setState(
        activeSourceId: String,
        keyword: String,
        items: List<MediaItem>,
        statusMessage: String
    ) {
        this.activeSourceId = activeSourceId
        this.currentKeyword = keyword
        this.currentItems = items
        this.statusMessage = statusMessage
        searchBtn.text = if (keyword.isEmpty()) "🔍 输入关键词搜表情…" else "🔍 $keyword"
        searchBtn.setTextColor(if (keyword.isEmpty()) palette.hintText else palette.keyText)
        refreshBtn.visibility = if (activeSourceId == ChineseBqbProvider.SOURCE_ID) View.VISIBLE else View.GONE
        rebuildSourceChips()
        rebuildGrid()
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

    private fun rebuildSourceChips() {
        sourceRow.removeAllViews()
        val sources = buildList {
            add(SOURCE_FAV to "收藏")
            if (config.chineseBqbEnabled) add(ChineseBqbProvider.SOURCE_ID to "ChineseBQB")
            if (config.apihzEnabled) add(ApihzMediaProvider.SOURCE_ID to "接口盒子")
            if (config.customSourceEnabled) add(CustomMediaProvider.SOURCE_ID to "自定义源")
        }
        val gap = (5f * density).roundToInt()
        for ((id, label) in sources) {
            val selected = id == activeSourceId
            val chip = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (selected) palette.accentText else palette.keyText)
                background = GradientDrawable().apply {
                    setColor(if (selected) palette.accentBg else palette.keyBg)
                    cornerRadius = 10f * density
                }
                val hp = (10f * density).roundToInt()
                setPadding(hp, (2f * density).roundToInt(), hp, (2f * density).roundToInt())
                setOnClickListener { listener?.onSourceSelected(id) }
            }
            sourceRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, (22f * density).roundToInt()).apply {
                marginEnd = gap
            })
        }
    }

    private fun buildHotTags() {
        hotRow.removeAllViews()
        val gap = (5f * density).roundToInt()
        for (tag in hotTags) {
            val tv = TextView(context).apply {
                text = tag
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(palette.hintText)
                background = GradientDrawable().apply {
                    setColor(palette.toolbarBg)
                    cornerRadius = 8f * density
                }
                val hp = (8f * density).roundToInt()
                setPadding(hp, (2f * density).roundToInt(), hp, (2f * density).roundToInt())
                setOnClickListener { listener?.onHotTagClicked(tag) }
            }
            hotRow.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, (22f * density).roundToInt()).apply {
                marginEnd = gap
            })
        }
    }

    /** 关闭面板或刷新网格时立即取消上一批在途图片请求，节省流量与内存。 */
    fun cancelPendingLoads() {
        for (d in activeDisposables) {
            runCatching { d.dispose() }
        }
        activeDisposables.clear()
    }

    override fun onDetachedFromWindow() {
        cancelPendingLoads()
        super.onDetachedFromWindow()
    }

    private fun rebuildGrid() {
        cancelPendingLoads()
        gridContainer.removeAllViews()
        if (statusMessage.isNotEmpty() && currentItems.isEmpty()) {
            val tv = TextView(context).apply {
                text = statusMessage
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(palette.hintText)
                val p = (16f * density).roundToInt()
                setPadding(p, p, p, p)
            }
            gridContainer.addView(tv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }

        if (statusMessage.isNotEmpty()) {
            val hint = TextView(context).apply {
                text = statusMessage
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(palette.hintText)
                setPadding((4f * density).roundToInt(), 0, 0, (4f * density).roundToInt())
            }
            gridContainer.addView(hint)
        }

        val cols = if (isLandscape) 6 else 4
        val gap = (5f * density).roundToInt()
        val cellH = (74f * density).roundToInt()
        val loader = ShurufaHttpClient.imageLoader(context)

        var i = 0
        while (i < currentItems.size) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
            }
            for (c in 0 until cols) {
                val item = currentItems.getOrNull(i + c)
                if (item == null) {
                    row.addView(View(context), LayoutParams(0, cellH, 1f).apply {
                        if (c < cols - 1) marginEnd = gap
                    })
                    continue
                }
                val iv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        setColor(palette.keyBg)
                        cornerRadius = 8f * density
                    }
                    clipToOutline = true
                    setOnClickListener { listener?.onMediaClicked(item) }
                    setOnLongClickListener {
                        listener?.onMediaLongPressed(item)
                        true
                    }
                }
                val previewUrl = if (item.isGifHint) item.url else (item.thumbUrl ?: item.url)
                val req = ImageRequest.Builder(context)
                    .data(previewUrl)
                    .size(240, 240)
                    .target(iv)
                    .build()
                activeDisposables.add(loader.enqueue(req))

                row.addView(iv, LayoutParams(0, cellH, 1f).apply {
                    if (c < cols - 1) marginEnd = gap
                })
            }
            gridContainer.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = gap
            })
            i += cols
        }
    }

    companion object {
        const val SOURCE_FAV = "favorites"
    }
}
