package io.github.hwebuse.shurufa.ime

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.config.OneHandMode
import io.github.hwebuse.shurufa.ui.SettingsActivity

/**
 * Shurufa 核心输入法服务（阶段 1：纯 Kotlin 离线键盘 + MIUI 14 适配 + 密码框隐私熔断）。
 */
class ShurufaInputMethodService :
    InputMethodService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: ImePreferences
    private lateinit var hapticHelper: HapticHelper
    private var rootView: KeyboardRootView? = null

    private var config: ImeConfig = ImeConfig()
    private var fieldProfile: InputFieldClassifier.FieldProfile = InputFieldClassifier.classify(null)
    private var currentLayout: InputFieldClassifier.LayoutMode = InputFieldClassifier.LayoutMode.QWERTY
    private var shiftState: QwertyKeyboardView.ShiftState = QwertyKeyboardView.ShiftState.OFF

    // 临时退格快删撤销缓冲（密码框熔断期间严禁写入！）
    private val undoBuffer = StringBuilder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clearUndoRunnable = Runnable { clearUndoBuffer(refreshToolbar = true) }

    override fun onCreate() {
        super.onCreate()
        prefs = ImePreferences(this)
        hapticHelper = HapticHelper(this)
        config = prefs.load()
        prefs.registerListener(this)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(clearUndoRunnable)
        clearUndoBuffer(refreshToolbar = false)
        prefs.unregisterListener(this)
        super.onDestroy()
    }

    /**
     * 铁律 / MIUI 适配：横屏时绝不弹出遮挡聊天的全屏白框。
     */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val root = KeyboardRootView(this)
        rootView = root
        bindListeners(root)
        syncViews()
        return root
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        applyEditorInfo(attribute)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        config = prefs.load()
        applyEditorInfo(info)
        syncViews()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        rootView?.qwertyView?.cancelActiveTouches()
        rootView?.numericView?.cancelActiveTouches()
        rootView?.popupOverlay?.hide()
        clearUndoBuffer(refreshToolbar = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rootView?.applyPalette(KeyboardPalette.fromContext(this))
        syncViews()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        config = prefs.load()
        syncViews()
    }

    private fun applyEditorInfo(info: EditorInfo?) {
        fieldProfile = InputFieldClassifier.classify(info)
        currentLayout = fieldProfile.initialLayout
        shiftState = QwertyKeyboardView.ShiftState.OFF
        // 切换输入框或进入密码框时立即清空任何撤销缓存
        clearUndoBuffer(refreshToolbar = false)
    }

    private fun effectiveChineseMode(): Boolean =
        if (fieldProfile.isPassword) false else config.chineseMode

    private fun isLandscapeNow(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun syncViews() {
        val root = rootView ?: return
        val landscape = isLandscapeNow()
        root.applyPalette(KeyboardPalette.fromContext(this))
        root.applyLayoutConfig(config, landscape)
        root.showLayout(currentLayout)
        root.toolbarView.updateState(
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount()
        )
        root.qwertyView.updateState(
            config = config,
            effectiveChineseMode = effectiveChineseMode(),
            passwordMode = fieldProfile.isPassword,
            shiftState = shiftState,
            enterLabel = fieldProfile.actionLabel,
            isLandscape = landscape
        )
        root.numericView.updateState(
            config = config,
            enterLabel = fieldProfile.actionLabel,
            isLandscape = landscape
        )
    }

    private fun bindListeners(root: KeyboardRootView) {
        root.sideControlListener = object : KeyboardRootView.SideControlListener {
            override fun onFlipOneHandSide() {
                val next = if (config.oneHandMode == OneHandMode.LEFT) OneHandMode.RIGHT else OneHandMode.LEFT
                prefs.setOneHandMode(next)
            }

            override fun onExitOneHandMode() {
                prefs.setOneHandMode(OneHandMode.OFF)
            }
        }

        root.toolbarView.listener = object : ToolbarView.Listener {
            override fun onEmojiClicked() {
                showHintToast("表情与搜图面板将在阶段 3~4 上线")
            }

            override fun onClipboardClicked() {
                showHintToast("本地防刷屏剪贴板将在阶段 3 上线")
            }

            override fun onEditPanelClicked() {
                showHintToast("快捷编辑面板将在阶段 3 上线")
            }

            override fun onToggleTraditional() {
                if (fieldProfile.isPassword) return
                val next = !config.traditionalMode
                prefs.setTraditionalMode(next)
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
            }

            override fun onSettingsClicked() {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                val intent = Intent(this@ShurufaInputMethodService, SettingsActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }

            override fun onHideKeyboard() {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                requestHideSelf(0)
            }

            override fun onUndoDeleteClicked() {
                if (fieldProfile.isPassword || undoBuffer.isEmpty()) return
                val restored = undoBuffer.toString()
                currentInputConnection?.commitText(restored, 1)
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                clearUndoBuffer(refreshToolbar = true)
            }

            override fun onDismissUndoClicked() {
                clearUndoBuffer(refreshToolbar = true)
            }
        }

        root.qwertyView.listener = object : QwertyKeyboardView.Listener {
            override fun onCommitText(text: String, isFunctionFeedback: Boolean) {
                clearUndoBuffer(refreshToolbar = true)
                currentInputConnection?.commitText(text, 1)
            }

            override fun onShiftChanged(state: QwertyKeyboardView.ShiftState) {
                shiftState = state
                root.qwertyView.updateState(
                    config = config,
                    effectiveChineseMode = effectiveChineseMode(),
                    passwordMode = fieldProfile.isPassword,
                    shiftState = shiftState,
                    enterLabel = fieldProfile.actionLabel,
                    isLandscape = isLandscapeNow()
                )
            }

            override fun onBackspaceTap() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceRepeat() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceSwipeStart() = beginBackspaceSwipeUndo()
            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()
            override fun onCursorMove(deltaSteps: Int) = moveCursor(deltaSteps)

            override fun onSwitchToNumeric() {
                currentLayout = InputFieldClassifier.LayoutMode.NUMERIC
                root.showLayout(currentLayout)
            }

            override fun onSymbolPanelClicked() {
                showHintToast("完整符号面板将在阶段 3 上线；当前可上滑字母键直出符号")
            }

            override fun onToggleChineseMode() {
                if (fieldProfile.isPassword) {
                    showHintToast("密码框已启用隐私熔断，保持纯英文无联想模式")
                    return
                }
                prefs.setChineseMode(!config.chineseMode)
            }

            override fun onEnterPressed() = handleEnterAction()

            override fun onKeyPopupShow(centerXInKeyboard: Float, topYInKeyboard: Float, label: String, highlight: Boolean) {
                root.showKeyPopup(root.qwertyView, centerXInKeyboard, topYInKeyboard, label, highlight)
            }

            override fun onKeyPopupHide() {
                root.popupOverlay.hide()
            }

            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey)
            }

            override fun onHapticTick() {
                hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)
            }
        }

        root.numericView.listener = object : NumericKeyboardView.Listener {
            override fun onCommitText(text: String) {
                clearUndoBuffer(refreshToolbar = true)
                currentInputConnection?.commitText(text, 1)
            }

            override fun onBackspaceTap() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceRepeat() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceSwipeStart() = beginBackspaceSwipeUndo()
            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()

            override fun onReturnToQwerty() {
                currentLayout = InputFieldClassifier.LayoutMode.QWERTY
                root.showLayout(currentLayout)
            }

            override fun onEnterPressed() = handleEnterAction()

            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey)
            }

            override fun onHapticTick() {
                hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)
            }
        }
    }

    private fun beginBackspaceSwipeUndo() {
        mainHandler.removeCallbacks(clearUndoRunnable)
        undoBuffer.setLength(0)
    }

    private fun finishBackspaceSwipeUndo() {
        if (fieldProfile.isPassword || undoBuffer.isEmpty()) {
            clearUndoBuffer(refreshToolbar = true)
            return
        }
        refreshToolbar()
        mainHandler.removeCallbacks(clearUndoRunnable)
        mainHandler.postDelayed(clearUndoRunnable, UNDO_DISPLAY_MS)
    }

    private fun clearUndoBuffer(refreshToolbar: Boolean) {
        mainHandler.removeCallbacks(clearUndoRunnable)
        val hadData = undoBuffer.isNotEmpty()
        undoBuffer.setLength(0)
        if (refreshToolbar && hadData) {
            refreshToolbar()
        }
    }

    private fun currentUndoVisibleCharCount(): Int =
        if (fieldProfile.isPassword || undoBuffer.isEmpty()) 0
        else undoBuffer.codePointCount(0, undoBuffer.length)

    private fun refreshToolbar() {
        rootView?.toolbarView?.updateState(
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount()
        )
    }

    private fun deleteOneGrapheme(recordUndo: Boolean) {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            if (recordUndo && !fieldProfile.isPassword) {
                undoBuffer.insert(0, selected)
            }
            ic.commitText("", 1)
            return
        }

        // 先读取光标前最多 2 个 UTF-16 单元，避免误删半个 Emoji 代理对
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (before.isEmpty()) {
            if (!recordUndo) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
            return
        }
        val codePoint = Character.codePointBefore(before, before.length)
        val charCount = Character.charCount(codePoint)
        val deletedChunk = before.substring(before.length - charCount)

        if (recordUndo && !fieldProfile.isPassword) {
            undoBuffer.insert(0, deletedChunk)
        }
        ic.deleteSurroundingText(charCount, 0)
    }

    private fun moveCursor(deltaSteps: Int) {
        if (deltaSteps == 0) return
        val keyCode = if (deltaSteps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val count = kotlin.math.abs(deltaSteps).coerceAtMost(8)
        repeat(count) {
            sendDownUpKeyEvents(keyCode)
        }
    }

    private fun handleEnterAction() {
        clearUndoBuffer(refreshToolbar = true)
        val ic = currentInputConnection ?: return
        if (fieldProfile.performsEditorAction) {
            val handled = ic.performEditorAction(fieldProfile.actionId)
            if (!handled) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }
        } else {
            ic.commitText("\n", 1)
        }
    }

    private fun showHintToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val UNDO_DISPLAY_MS = 3000L
    }
}
