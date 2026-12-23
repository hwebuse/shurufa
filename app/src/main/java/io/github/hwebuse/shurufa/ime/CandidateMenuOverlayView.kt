package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.engine.Candidate
import kotlin.math.roundToInt

/**
 * 窗口内轻量级候选词长按菜单浮层（置顶此词 / 删除自造词或重置词频）。
 */
class CandidateMenuOverlayView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onPinToggled(candidate: Candidate)
        fun onDeleteOrReset(candidate: Candidate)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var currentCandidate: Candidate? = null
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val titleText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
    }
    private val metaText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER
    }
    private val pinBtn = makeButton("置顶此词")
    private val deleteBtn = makeButton("删除自造词 / 重置词频")
    private val cancelBtn = makeButton("取消")

    init {
        visibility = View.GONE
        isClickable = true
        isFocusable = true
        setBackgroundColor(Color.argb(110, 0, 0, 0))
        setOnClickListener { hide() }

        val padH = (20f * density).roundToInt()
        val padV = (14f * density).roundToInt()
        card.setPadding(padH, padV, padH, padV)
        card.isClickable = true

        card.addView(titleText)
        card.addView(metaText, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = (2f * density).roundToInt()
            bottomMargin = (10f * density).roundToInt()
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val lpBtn = LinearLayout.LayoutParams(0, (40f * density).roundToInt(), 1f).apply {
            marginStart = (4f * density).roundToInt()
            marginEnd = (4f * density).roundToInt()
        }
        row.addView(pinBtn, lpBtn)
        row.addView(deleteBtn, LinearLayout.LayoutParams(0, (40f * density).roundToInt(), 1.25f).apply {
            marginStart = (4f * density).roundToInt()
            marginEnd = (4f * density).roundToInt()
        })
        card.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        card.addView(cancelBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (36f * density).roundToInt()).apply {
            topMargin = (8f * density).roundToInt()
        })

        val cardLp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            marginStart = (20f * density).roundToInt()
            marginEnd = (20f * density).roundToInt()
        }
        addView(card, cardLp)

        pinBtn.setOnClickListener {
            currentCandidate?.let { listener?.onPinToggled(it) }
            hide()
        }
        deleteBtn.setOnClickListener {
            currentCandidate?.let { listener?.onDeleteOrReset(it) }
            hide()
        }
        cancelBtn.setOnClickListener { hide() }

        applyPalette(palette)
    }

    private fun makeButton(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        card.background = GradientDrawable().apply {
            setColor(palette.popupBg)
            cornerRadius = 14f * density
            setStroke((1f * density).roundToInt().coerceAtLeast(1), palette.popupBorder)
        }
        titleText.setTextColor(palette.keyText)
        metaText.setTextColor(palette.hintText)

        pinBtn.setTextColor(palette.accentText)
        pinBtn.background = GradientDrawable().apply {
            setColor(palette.accentBg)
            cornerRadius = 8f * density
        }
        deleteBtn.setTextColor(palette.undoText)
        deleteBtn.background = GradientDrawable().apply {
            setColor(palette.undoBg)
            cornerRadius = 8f * density
        }
        cancelBtn.setTextColor(palette.keyText)
        cancelBtn.background = GradientDrawable().apply {
            setColor(palette.funcKeyBg)
            cornerRadius = 8f * density
        }
    }

    fun show(candidate: Candidate) {
        currentCandidate = candidate
        titleText.text = candidate.displayWord
        val modeLabel = if (candidate.matchedMode == "wubi") "五笔" else "拼音"
        val hintExtra = candidate.wubiHint?.takeIf { candidate.matchedMode == "pinyin" }
            ?.let { " · 五笔反查: $it" }
            .orEmpty()
        metaText.text = "$modeLabel · ${candidate.code}$hintExtra"
        pinBtn.text = if (candidate.pinned) "取消置顶" else "置顶此词"
        visibility = View.VISIBLE
    }

    fun hide() {
        currentCandidate = null
        visibility = View.GONE
    }
}
