package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.config.OneHandMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 键盘根容器：
 * - 统一承载工具条、26 键主键盘、专用数字键盘、窗口内气泡浮层
 * - 适配 MIUI 14 / HyperOS 全面屏手势区（WindowInsets + 额外抬高 0~48dp）
 * - 支持单手贴边模式（左/右 82% 宽度 + 侧边一键换边/还原按钮）
 */
class KeyboardRootView(context: Context) : FrameLayout(context) {

    interface SideControlListener {
        fun onFlipOneHandSide()
        fun onExitOneHandMode()
    }

    var sideControlListener: SideControlListener? = null

    val toolbarView = ToolbarView(context)
    val qwertyView = QwertyKeyboardView(context)
    val numericView = NumericKeyboardView(context)
    val candidatePanelView = CandidatePanelView(context)
    val clipboardPanelView = ClipboardPanelView(context)
    val editPanelView = EditPanelView(context)
    val emojiSymbolPanelView = EmojiSymbolPanelView(context)
    val mediaSearchPanelView = MediaSearchPanelView(context)
    val popupOverlay = KeyPopupOverlayView(context)
    val candidateMenuOverlay = CandidateMenuOverlayView(context)
    val stickerActionOverlay = StickerActionOverlayView(context)

    enum class PanelMode {
        QWERTY, NUMERIC, CANDIDATES, CLIPBOARD, EDIT, EMOJI_SYMBOL, MEDIA_SEARCH
    }

    private val density = resources.displayMetrics.density
    private val keyboardPanel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val bodyRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }
    private val sideRail = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val flipSideBtn = TextView(context).apply {
        text = "⇆"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Typeface.DEFAULT_BOLD
        contentDescription = "切换单手方向"
    }
    private val exitOneHandBtn = TextView(context).apply {
        text = "⤢"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Typeface.DEFAULT_BOLD
        contentDescription = "退出单手模式"
    }
    private val bottomSpacer = View(context)
    private val mainColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var systemBottomInsetPx = 0
    private var systemLeftInsetPx = 0
    private var systemRightInsetPx = 0
    private var isLandscape = false
    private var appliedOneHandMode: OneHandMode? = null
    private val overlayLoc = IntArray(2)
    private val sourceLoc = IntArray(2)

    init {
        clipChildren = false
        clipToPadding = false
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        keyboardPanel.addView(
            qwertyView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        numericView.visibility = View.GONE
        keyboardPanel.addView(
            numericView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        candidatePanelView.visibility = View.GONE
        keyboardPanel.addView(
            candidatePanelView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        clipboardPanelView.visibility = View.GONE
        keyboardPanel.addView(
            clipboardPanelView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        editPanelView.visibility = View.GONE
        keyboardPanel.addView(
            editPanelView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        emojiSymbolPanelView.visibility = View.GONE
        keyboardPanel.addView(
            emojiSymbolPanelView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        mediaSearchPanelView.visibility = View.GONE
        keyboardPanel.addView(
            mediaSearchPanelView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )

        val sideBtnLp = LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT,
            (56f * density).roundToInt()
        ).apply {
            topMargin = (8f * density).roundToInt()
            bottomMargin = (8f * density).roundToInt()
        }
        sideRail.addView(exitOneHandBtn, sideBtnLp)
        sideRail.addView(flipSideBtn, LinearLayout.LayoutParams(sideBtnLp))

        flipSideBtn.setOnClickListener { sideControlListener?.onFlipOneHandSide() }
        exitOneHandBtn.setOnClickListener { sideControlListener?.onExitOneHandMode() }

        bodyRow.addView(
            sideRail,
            LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 0f)
        )
        bodyRow.addView(
            keyboardPanel,
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        )

        mainColumn.addView(
            toolbarView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        mainColumn.addView(
            bodyRow,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        mainColumn.addView(
            bottomSpacer,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0)
        )

        addView(
            mainColumn,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )
        addView(
            popupOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )
        addView(
            candidateMenuOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )
        addView(
            stickerActionOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            systemBottomInsetPx = max(nav.bottom, cutout.bottom)
            systemLeftInsetPx = cutout.left
            systemRightInsetPx = cutout.right
            applyInsetsAndPadding()
            insets
        }

        applyPalette(palette)
    }

    /**
     * 关键修复：FrameLayout 默认在 AT_MOST 下测量 MATCH_PARENT 透明浮层时会撑满整屏，
     * 导致键盘被顶到屏幕上方。这里强制以 mainColumn 真实高度作为根容器高度，
     * 再把浮层精确约束到键盘区域内。
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalWidth = MeasureSpec.getSize(widthMeasureSpec)
        val innerWidth = (totalWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val innerWSpec = MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY)

        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val availH = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom).coerceAtLeast(0)
        val mainHSpec = if (hMode == MeasureSpec.UNSPECIFIED) {
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        } else {
            MeasureSpec.makeMeasureSpec(availH, MeasureSpec.AT_MOST)
        }

        mainColumn.measure(innerWSpec, mainHSpec)
        val measuredMainH = mainColumn.measuredHeight
        val overlayHSpec = MeasureSpec.makeMeasureSpec(measuredMainH, MeasureSpec.EXACTLY)

        popupOverlay.measure(innerWSpec, overlayHSpec)
        candidateMenuOverlay.measure(innerWSpec, overlayHSpec)
        stickerActionOverlay.measure(innerWSpec, overlayHSpec)

        val totalHeight = measuredMainH + paddingTop + paddingBottom
        setMeasuredDimension(totalWidth, totalHeight)
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        setBackgroundColor(palette.keyboardBg)
        toolbarView.applyPalette(palette)
        qwertyView.applyPalette(palette)
        numericView.applyPalette(palette)
        candidatePanelView.applyPalette(palette)
        clipboardPanelView.applyPalette(palette)
        editPanelView.applyPalette(palette)
        emojiSymbolPanelView.applyPalette(palette)
        mediaSearchPanelView.applyPalette(palette)
        popupOverlay.applyPalette(palette)
        candidateMenuOverlay.applyPalette(palette)
        stickerActionOverlay.applyPalette(palette)
        flipSideBtn.setTextColor(palette.keyText)
        exitOneHandBtn.setTextColor(palette.keyText)
        sideRail.setBackgroundColor(palette.toolbarBg)
        bottomSpacer.setBackgroundColor(palette.keyboardBg)
    }

    fun applyLayoutConfig(config: ImeConfig, isLandscape: Boolean) {
        this.config = config
        this.isLandscape = isLandscape
        applyOneHandLayout()
        applyInsetsAndPadding()
    }

    fun showPanel(panel: PanelMode) {
        popupOverlay.hide()
        if (panel != PanelMode.QWERTY) {
            qwertyView.cancelActiveTouches()
        }
        if (panel != PanelMode.NUMERIC) {
            numericView.cancelActiveTouches()
        }
        qwertyView.visibility = if (panel == PanelMode.QWERTY) View.VISIBLE else View.GONE
        numericView.visibility = if (panel == PanelMode.NUMERIC) View.VISIBLE else View.GONE
        candidatePanelView.visibility = if (panel == PanelMode.CANDIDATES) View.VISIBLE else View.GONE
        clipboardPanelView.visibility = if (panel == PanelMode.CLIPBOARD) View.VISIBLE else View.GONE
        editPanelView.visibility = if (panel == PanelMode.EDIT) View.VISIBLE else View.GONE
        emojiSymbolPanelView.visibility = if (panel == PanelMode.EMOJI_SYMBOL) View.VISIBLE else View.GONE
        mediaSearchPanelView.visibility = if (panel == PanelMode.MEDIA_SEARCH) View.VISIBLE else View.GONE
    }

    fun showKeyPopup(sourceView: View, centerXInSource: Float, topYInSource: Float, label: String, accent: Boolean) {
        popupOverlay.getLocationInWindow(overlayLoc)
        sourceView.getLocationInWindow(sourceLoc)
        val cx = sourceLoc[0] - overlayLoc[0] + centerXInSource
        val topY = sourceLoc[1] - overlayLoc[1] + topYInSource
        popupOverlay.show(cx, topY, label, accent)
    }

    private fun applyOneHandLayout() {
        val mode = if (isLandscape) OneHandMode.OFF else config.oneHandMode
        if (appliedOneHandMode == mode) return
        appliedOneHandMode = mode
        bodyRow.removeAllViews()
        when (mode) {
            OneHandMode.OFF -> {
                sideRail.visibility = View.GONE
                bodyRow.addView(
                    keyboardPanel,
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                )
            }
            OneHandMode.LEFT -> {
                sideRail.visibility = View.VISIBLE
                bodyRow.addView(
                    keyboardPanel,
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.82f)
                )
                bodyRow.addView(
                    sideRail,
                    LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 0.18f)
                )
            }
            OneHandMode.RIGHT -> {
                sideRail.visibility = View.VISIBLE
                bodyRow.addView(
                    sideRail,
                    LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 0.18f)
                )
                bodyRow.addView(
                    keyboardPanel,
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.82f)
                )
            }
        }
    }

    private fun applyInsetsAndPadding() {
        val extraPx = if (isLandscape) 0 else (config.bottomPaddingExtraDp * density).roundToInt()
        val targetBottom = systemBottomInsetPx + extraPx
        val lp = bottomSpacer.layoutParams
        if (lp.height != targetBottom) {
            lp.height = targetBottom
            bottomSpacer.layoutParams = lp
        }
        setPadding(systemLeftInsetPx, 0, systemRightInsetPx, 0)
    }
}
