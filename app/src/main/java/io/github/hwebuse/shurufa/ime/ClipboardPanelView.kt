package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.data.ClipboardFilter
import io.github.hwebuse.shurufa.data.ClipboardItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 本地离线剪贴板面板（固定与主键盘等高，杜绝高度跳动）。
 * 严守 Android 12 防刷屏规范：不轮询剪贴板，提供手动「读当前」兜底。
 */
class ClipboardPanelView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onClipSelected(text: String)
        fun onClipPinToggled(id: Long)
        fun onClipDeleted(id: Long)
        fun onClearUnpinned()
        fun onReadCurrentClipboard()
        fun onReturnToKeyboard()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var palette: KeyboardPalette = KeyboardPalette.fromContext(context)
    private var config: ImeConfig = ImeConfig()
    private var isLandscape: Boolean = false
    private var passwordMode: Boolean = false
    private var items: List<ClipboardItem> = emptyList()

    private val header = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val backBtn = makeHeaderBtn("← 返回")
    private val titleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val readNowBtn = makeHeaderBtn("读当前")
    private val clearBtn = makeHeaderBtn("清空")

    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = true
    }
    private val listContainer = LinearLayout(context).apply {
        orientation = VERTICAL
    }
    private val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    init {
        orientation = VERTICAL
        val pad = (6f * density).roundToInt()
        header.setPadding(pad, (4f * density).roundToInt(), pad, (4f * density).roundToInt())
        header.addView(backBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (32f * density).roundToInt()))
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = pad
            marginEnd = pad
        })
        header.addView(readNowBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (32f * density).roundToInt()).apply {
            marginEnd = (4f * density).roundToInt()
        })
        header.addView(clearBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (32f * density).roundToInt()))

        listContainer.setPadding(pad, pad, pad, pad)
        scrollView.addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (40f * density).roundToInt()))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        backBtn.setOnClickListener { listener?.onReturnToKeyboard() }
        readNowBtn.setOnClickListener { listener?.onReadCurrentClipboard() }
        clearBtn.setOnClickListener { listener?.onClearUnpinned() }

        applyPalette(palette)
    }

    private fun makeHeaderBtn(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        val hp = (10f * density).roundToInt()
        setPadding(hp, 0, hp, 0)
    }

    fun applyPalette(palette: KeyboardPalette) {
        this.palette = palette
        setBackgroundColor(palette.keyboardBg)
        header.setBackgroundColor(palette.toolbarBg)
        titleView.setTextColor(palette.keyText)
        listOf(backBtn, readNowBtn, clearBtn).forEach { btn ->
            btn.setTextColor(if (btn === clearBtn) palette.undoText else palette.keyText)
            btn.background = GradientDrawable().apply {
                setColor(if (btn === clearBtn) palette.undoBg else palette.funcKeyBg)
                cornerRadius = 6f * density
            }
        }
        rebuildList()
    }

    fun updateConfig(config: ImeConfig, isLandscape: Boolean) {
        val heightChanged = this.config.heightScalePercent != config.heightScalePercent ||
            this.isLandscape != isLandscape
        this.config = config
        this.isLandscape = isLandscape
        if (heightChanged) requestLayout()
    }

    fun updateItems(items: List<ClipboardItem>, passwordMode: Boolean) {
        this.items = items
        this.passwordMode = passwordMode
        val normalCount = items.count { !it.pinned }
        val pinnedCount = items.count { it.pinned }
        titleView.text = if (passwordMode) {
            "🔒 密码框已暂停剪贴板"
        } else {
            "普通 $normalCount/${ClipboardFilter.MAX_NORMAL_RECORDS} · 置顶 $pinnedCount"
        }
        readNowBtn.visibility = if (passwordMode) View.GONE else View.VISIBLE
        clearBtn.visibility = if (passwordMode || normalCount == 0) View.GONE else View.VISIBLE
        rebuildList()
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

    private fun rebuildList() {
        listContainer.removeAllViews()
        if (passwordMode) {
            listContainer.addView(makeEmptyView("隐私熔断已生效：密码框内禁止读取或写入剪贴板。"))
            return
        }
        if (items.isEmpty()) {
            listContainer.addView(
                makeEmptyView("暂无记录。复制文本后将自动记录（敏感内容自动跳过）。\n若系统限制后台读取，可点右上角「读当前」。")
            )
            return
        }

        val cardPadH = (10f * density).roundToInt()
        val cardPadV = (8f * density).roundToInt()
        val gap = (6f * density).roundToInt()

        for (item in items) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(cardPadH, cardPadV, cardPadH, cardPadV)
                background = GradientDrawable().apply {
                    setColor(palette.keyBg)
                    cornerRadius = 8f * density
                    if (item.pinned) {
                        setStroke((1.5f * density).roundToInt().coerceAtLeast(1), palette.accentBg)
                    }
                }
            }

            val textCol = LinearLayout(context).apply {
                orientation = VERTICAL
            }
            val preview = TextView(context).apply {
                text = item.content.replace('\n', ' ')
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.keyText)
            }
            val meta = TextView(context).apply {
                val tag = if (item.pinned) "📌 置顶 · " else ""
                text = "$tag${formatTime(item.createdTs)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(if (item.pinned) palette.accentBg else palette.hintText)
            }
            textCol.addView(preview)
            textCol.addView(meta, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (2f * density).roundToInt()
            })

            val pinBtn = TextView(context).apply {
                text = if (item.pinned) "已顶" else "置顶"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (item.pinned) palette.accentText else palette.keyText)
                background = GradientDrawable().apply {
                    setColor(if (item.pinned) palette.accentBg else palette.funcKeyBg)
                    cornerRadius = 6f * density
                }
                val hp = (8f * density).roundToInt()
                setPadding(hp, (6f * density).roundToInt(), hp, (6f * density).roundToInt())
                setOnClickListener { listener?.onClipPinToggled(item.id) }
            }

            val delBtn = TextView(context).apply {
                text = "删"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.undoText)
                background = GradientDrawable().apply {
                    setColor(palette.undoBg)
                    cornerRadius = 6f * density
                }
                val hp = (9f * density).roundToInt()
                setPadding(hp, (6f * density).roundToInt(), hp, (6f * density).roundToInt())
                setOnClickListener { listener?.onClipDeleted(item.id) }
            }

            row.setOnClickListener { listener?.onClipSelected(item.content) }
            row.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (8f * density).roundToInt()
            })
            row.addView(pinBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (5f * density).roundToInt()
            })
            row.addView(delBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            listContainer.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = gap
            })
        }
    }

    private fun makeEmptyView(message: String): TextView = TextView(context).apply {
        text = message
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(palette.hintText)
        val p = (20f * density).roundToInt()
        setPadding(p, p, p, p)
    }

    private fun formatTime(ts: Long): String {
        val diff = System.currentTimeMillis() - ts
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            else -> dateFmt.format(Date(ts))
        }
    }
}
