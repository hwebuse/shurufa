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
import io.github.hwebuse.shurufa.media.MediaItem
import kotlin.math.roundToInt

/**
 * 表情包长按三级操作菜单浮层（分享 / 保存到相册 / 收藏或取消收藏）。
 */
class StickerActionOverlayView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onShare(item: MediaItem)
        fun onSaveToGallery(item: MediaItem)
        fun onToggleFavorite(item: MediaItem)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var currentItem: MediaItem? = null
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
    }
    private val titleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        gravity = Gravity.CENTER
    }
    private val shareBtn = makeBtn("系统分享")
    private val saveBtn = makeBtn("保存到相册")
    private val favBtn = makeBtn("收藏到本地")
    private val cancelBtn = makeBtn("取消")

    init {
        visibility = View.GONE
        isClickable = true
        isFocusable = true
        setBackgroundColor(Color.argb(115, 0, 0, 0))
        setOnClickListener { hide() }

        val p = (16f * density).roundToInt()
        card.setPadding(p, p, p, p)
        card.addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val lp = LinearLayout.LayoutParams(0, (38f * density).roundToInt(), 1f).apply {
            topMargin = (10f * density).roundToInt()
            marginEnd = (4f * density).roundToInt()
        }
        row.addView(shareBtn, lp)
        row.addView(saveBtn, LinearLayout.LayoutParams(lp))
        row.addView(favBtn, LinearLayout.LayoutParams(0, (38f * density).roundToInt(), 1f).apply {
            topMargin = (10f * density).roundToInt()
        })
        card.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        card.addView(cancelBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (34f * density).roundToInt()).apply {
            topMargin = (8f * density).roundToInt()
        })

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            marginStart = (18f * density).roundToInt()
            marginEnd = (18f * density).roundToInt()
        })

        shareBtn.setOnClickListener {
            currentItem?.let { listener?.onShare(it) }
            hide()
        }
        saveBtn.setOnClickListener {
            currentItem?.let { listener?.onSaveToGallery(it) }
            hide()
        }
        favBtn.setOnClickListener {
            currentItem?.let { listener?.onToggleFavorite(it) }
            hide()
        }
        cancelBtn.setOnClickListener { hide() }

        applyPalette(KeyboardPalette.fromContext(context))
    }

    private fun makeBtn(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun applyPalette(palette: KeyboardPalette) {
        card.background = GradientDrawable().apply {
            setColor(palette.popupBg)
            cornerRadius = 14f * density
            setStroke((1f * density).roundToInt().coerceAtLeast(1), palette.popupBorder)
        }
        titleView.setTextColor(palette.keyText)
        listOf(shareBtn, saveBtn).forEach {
            it.setTextColor(palette.keyText)
            it.background = GradientDrawable().apply {
                setColor(palette.funcKeyBg)
                cornerRadius = 8f * density
            }
        }
        favBtn.setTextColor(palette.accentText)
        favBtn.background = GradientDrawable().apply {
            setColor(palette.accentBg)
            cornerRadius = 8f * density
        }
        cancelBtn.setTextColor(palette.keyText)
        cancelBtn.background = GradientDrawable().apply {
            setColor(palette.keyboardBg)
            cornerRadius = 8f * density
        }
    }

    fun show(item: MediaItem, isFavorite: Boolean) {
        currentItem = item
        titleView.text = item.title.take(18)
        favBtn.text = if (isFavorite) "取消收藏" else "收藏到本地"
        visibility = View.VISIBLE
    }

    fun hide() {
        currentItem = null
        visibility = View.GONE
    }
}
