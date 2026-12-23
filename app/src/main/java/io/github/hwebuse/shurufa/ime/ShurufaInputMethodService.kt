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
import io.github.hwebuse.shurufa.engine.Candidate
import io.github.hwebuse.shurufa.engine.ShurufaEngine
import io.github.hwebuse.shurufa.ui.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Shurufa 核心输入法服务（阶段 2：86五笔 + 全拼混输 + 动态调频 + OpenCC 简繁 + MIUI 14 适配 + 密码框隐私熔断）。
 */
class ShurufaInputMethodService :
    InputMethodService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: ImePreferences
    private lateinit var hapticHelper: HapticHelper
    private lateinit var engine: ShurufaEngine
    private var rootView: KeyboardRootView? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val queryGeneration = AtomicLong(0L)

    private var config: ImeConfig = ImeConfig()
    private var fieldProfile: InputFieldClassifier.FieldProfile = InputFieldClassifier.classify(null)
    private var currentLayout: InputFieldClassifier.LayoutMode = InputFieldClassifier.LayoutMode.QWERTY
    private var shiftState: QwertyKeyboardView.ShiftState = QwertyKeyboardView.ShiftState.OFF

    // 组词状态（仅内存瞬态；密码框熔断期间严禁使用）
    private val composingBuffer = StringBuilder()
    private var displayComposing: String = ""
    private var currentCandidates: List<Candidate> = emptyList()
    private var candidatesExpanded: Boolean = false

    // 自造词连选缓冲（连续拼选 2~6 个汉字后写入 user_freq，密码框严禁写入）
    private val autoPhraseBuffer = StringBuilder()
    private var autoPhraseChunks = 0
    private var lastAutoPhraseTs = 0L

    // 临时退格快删撤销缓冲（密码框熔断期间严禁写入！）
    private val undoBuffer = StringBuilder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clearUndoRunnable = Runnable { clearUndoBuffer(refreshToolbar = true) }

    override fun onCreate() {
        super.onCreate()
        prefs = ImePreferences(this)
        hapticHelper = HapticHelper(this)
        engine = ShurufaEngine(this)
        config = prefs.load()
        prefs.registerListener(this)
        // 异步预热词库与 OpenCC 词典，避免阻塞键盘首次弹出
        serviceScope.launch {
            engine.warmUp()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(clearUndoRunnable)
        clearUndoBuffer(refreshToolbar = false)
        clearComposing(refreshUi = false)
        resetAutoPhraseBuffer()
        prefs.unregisterListener(this)
        serviceScope.cancel()
        engineExecutor.shutdownNow()
        engine.close()
        super.onDestroy()
    }

    /** 横屏不弹遮挡聊天的全屏白框 */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** 确保系统仅将键盘实际高度区域视为可触摸/遮挡区，上方内容完全可见可点 */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val root = rootView ?: return
        if (root.height > 0 && !isFullscreenMode) {
            val loc = IntArray(2)
            root.getLocationInWindow(loc)
            val top = loc[1].coerceAtLeast(0)
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
        }
    }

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
        rootView?.candidateMenuOverlay?.hide()
        clearComposing(refreshUi = false)
        clearUndoBuffer(refreshToolbar = false)
        resetAutoPhraseBuffer()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rootView?.applyPalette(KeyboardPalette.fromContext(this))
        syncViews()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        config = prefs.load()
        if (effectiveChineseMode() && composingBuffer.isNotEmpty()) {
            triggerEngineQuery()
        }
        syncViews()
    }

    private fun applyEditorInfo(info: EditorInfo?) {
        fieldProfile = InputFieldClassifier.classify(info)
        currentLayout = fieldProfile.initialLayout
        shiftState = QwertyKeyboardView.ShiftState.OFF
        clearComposing(refreshUi = false)
        clearUndoBuffer(refreshToolbar = false)
        resetAutoPhraseBuffer()
    }

    private fun effectiveChineseMode(): Boolean =
        if (fieldProfile.isPassword) false else config.chineseMode

    private fun isLandscapeNow(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun currentUndoVisibleCharCount(): Int =
        if (fieldProfile.isPassword || undoBuffer.isEmpty()) 0
        else undoBuffer.codePointCount(0, undoBuffer.length)

    private fun syncViews() {
        val root = rootView ?: return
        val landscape = isLandscapeNow()
        root.applyPalette(KeyboardPalette.fromContext(this))
        root.applyLayoutConfig(config, landscape)
        root.showLayout(currentLayout, candidatesExpanded && composingBuffer.isNotEmpty() && !fieldProfile.isPassword)
        root.toolbarView.updateState(
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount(),
            rawComposing = if (fieldProfile.isPassword) "" else composingBuffer.toString(),
            displayComposing = if (fieldProfile.isPassword) "" else displayComposing,
            candidates = if (fieldProfile.isPassword) emptyList() else currentCandidates,
            showWubiHint = config.showWubiReverseHint,
            expanded = candidatesExpanded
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
        root.candidatePanelView.updateConfig(config, landscape)
        root.candidatePanelView.setCandidates(if (fieldProfile.isPassword) emptyList() else currentCandidates)
    }

    private fun refreshToolbarAndPanel() {
        val root = rootView ?: return
        val activeComposing = !fieldProfile.isPassword && composingBuffer.isNotEmpty()
        root.showLayout(currentLayout, candidatesExpanded && activeComposing)
        root.toolbarView.updateState(
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount(),
            rawComposing = if (activeComposing) composingBuffer.toString() else "",
            displayComposing = if (activeComposing) displayComposing else "",
            candidates = if (activeComposing) currentCandidates else emptyList(),
            showWubiHint = config.showWubiReverseHint,
            expanded = candidatesExpanded
        )
        root.candidatePanelView.setCandidates(if (activeComposing) currentCandidates else emptyList())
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

            override fun onRawComposingClicked() {
                commitRawComposing()
            }

            override fun onCandidateSelected(candidate: Candidate) {
                commitCandidate(candidate)
            }

            override fun onCandidateLongPressed(candidate: Candidate) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                root.candidateMenuOverlay.show(candidate)
            }

            override fun onToggleExpandCandidates() {
                candidatesExpanded = !candidatesExpanded
                refreshToolbarAndPanel()
            }
        }

        root.candidatePanelView.listener = object : CandidatePanelView.Listener {
            override fun onCandidateSelected(candidate: Candidate) {
                commitCandidate(candidate)
            }

            override fun onCandidateLongPressed(candidate: Candidate) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                root.candidateMenuOverlay.show(candidate)
            }

            override fun onClosePanel() {
                candidatesExpanded = false
                refreshToolbarAndPanel()
            }
        }

        root.candidateMenuOverlay.listener = object : CandidateMenuOverlayView.Listener {
            override fun onPinToggled(candidate: Candidate) {
                serviceScope.launch {
                    val pinned = engine.togglePin(candidate)
                    withContext(Dispatchers.Main) {
                        showHintToast(if (pinned) "已置顶「${candidate.displayWord}」" else "已取消置顶「${candidate.displayWord}」")
                        triggerEngineQuery()
                    }
                }
            }

            override fun onDeleteOrReset(candidate: Candidate) {
                serviceScope.launch {
                    engine.deleteOrReset(candidate)
                    withContext(Dispatchers.Main) {
                        showHintToast("已删除/重置「${candidate.displayWord}」")
                        triggerEngineQuery()
                    }
                }
            }
        }

        root.qwertyView.listener = object : QwertyKeyboardView.Listener {
            override fun onCommitText(text: String, isFunctionFeedback: Boolean) {
                clearUndoBuffer(refreshToolbar = true)
                if (effectiveChineseMode()) {
                    // 1. 单个小写英文字母 -> 进入五拼混输组词
                    if (text.length == 1 && text[0] in 'a'..'z' && shiftState == QwertyKeyboardView.ShiftState.OFF) {
                        handleChineseLetterInput(text[0])
                        return
                    }
                    // 2. 空格 -> 有候选则上屏首选，否则直出空格
                    if (text == " " && composingBuffer.isNotEmpty()) {
                        val first = currentCandidates.firstOrNull()
                        if (first != null) {
                            commitCandidate(first)
                        } else {
                            commitRawComposing()
                        }
                        return
                    }
                    // 3. 组词期间输入标点/数字 -> 先上屏首选候选，再补标点
                    if (composingBuffer.isNotEmpty()) {
                        val first = currentCandidates.firstOrNull()
                        if (first != null) {
                            commitCandidate(first)
                        } else {
                            commitRawComposing()
                        }
                    }
                }
                resetAutoPhraseBuffer()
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

            override fun onBackspaceTap() {
                if (composingBuffer.isNotEmpty()) {
                    composingBuffer.deleteCharAt(composingBuffer.length - 1)
                    if (composingBuffer.isEmpty()) {
                        clearComposing(refreshUi = true)
                    } else {
                        triggerEngineQuery()
                    }
                } else {
                    resetAutoPhraseBuffer()
                    deleteOneGrapheme(recordUndo = false)
                }
            }

            override fun onBackspaceRepeat() {
                if (composingBuffer.isNotEmpty()) {
                    composingBuffer.setLength(0)
                    clearComposing(refreshUi = true)
                } else {
                    resetAutoPhraseBuffer()
                    deleteOneGrapheme(recordUndo = false)
                }
            }

            override fun onBackspaceSwipeStart() {
                if (composingBuffer.isNotEmpty()) {
                    clearComposing(refreshUi = true)
                }
                resetAutoPhraseBuffer()
                beginBackspaceSwipeUndo()
            }

            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()

            override fun onCursorMove(deltaSteps: Int) {
                resetAutoPhraseBuffer()
                moveCursor(deltaSteps)
            }

            override fun onSwitchToNumeric() {
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentLayout = InputFieldClassifier.LayoutMode.NUMERIC
                root.showLayout(currentLayout, false)
            }

            override fun onSymbolPanelClicked() {
                showHintToast("完整符号面板将在阶段 3 上线；当前可上滑字母键直出符号")
            }

            override fun onToggleChineseMode() {
                if (fieldProfile.isPassword) {
                    showHintToast("密码框已启用隐私熔断，保持纯英文无联想模式")
                    return
                }
                if (composingBuffer.isNotEmpty()) {
                    commitRawComposing()
                }
                resetAutoPhraseBuffer()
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
                resetAutoPhraseBuffer()
                currentInputConnection?.commitText(text, 1)
            }

            override fun onBackspaceTap() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceRepeat() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceSwipeStart() = beginBackspaceSwipeUndo()
            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()

            override fun onReturnToQwerty() {
                currentLayout = InputFieldClassifier.LayoutMode.QWERTY
                root.showLayout(currentLayout, false)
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

    private fun handleChineseLetterInput(ch: Char) {
        val options = config.toQueryOptions()
        // 五码顶字上屏：满 4 码后按第 5 键，若非拼音延续则自动上屏首选并以第 5 键起新码
        if (composingBuffer.length == 4 && currentCandidates.isNotEmpty()) {
            val snapshotCode = composingBuffer.toString()
            val firstCandidate = currentCandidates[0]
            engineExecutor.execute {
                val shouldPush = engine.shouldPushCommitOnFifthKey(snapshotCode, ch, options)
                mainHandler.post {
                    if (composingBuffer.toString() != snapshotCode) {
                        composingBuffer.append(ch)
                        triggerEngineQuery()
                        return@post
                    }
                    if (shouldPush) {
                        commitCandidate(firstCandidate)
                    }
                    composingBuffer.append(ch)
                    triggerEngineQuery()
                }
            }
            return
        }

        if (composingBuffer.length >= 24) {
            return
        }
        composingBuffer.append(ch)
        displayComposing = composingBuffer.toString()
        triggerEngineQuery()
    }

    private fun triggerEngineQuery() {
        val code = composingBuffer.toString()
        if (code.isEmpty() || fieldProfile.isPassword || !effectiveChineseMode()) {
            clearComposing(refreshUi = true)
            return
        }
        val gen = queryGeneration.incrementAndGet()
        val options = config.toQueryOptions()

        engineExecutor.execute {
            engine.warmUp()
            val result = engine.query(code, options)
            mainHandler.post {
                if (gen != queryGeneration.get()) return@post
                if (fieldProfile.isPassword || composingBuffer.toString() != result.rawCode) return@post

                // 防冲突四码自动上屏
                val auto = result.autoCommitCandidate
                if (auto != null) {
                    commitCandidate(auto)
                    return@post
                }

                displayComposing = result.displayComposing
                currentCandidates = result.candidates
                refreshToolbarAndPanel()
            }
        }
    }

    private fun commitCandidate(candidate: Candidate) {
        val ic = currentInputConnection ?: return
        ic.commitText(candidate.displayWord, 1)
        hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)

        // 严格防线：密码框熔断期间不记录词频与自造词
        if (!fieldProfile.isPassword) {
            serviceScope.launch {
                engine.recordSelection(candidate)
            }
            recordAutoPhraseChunk(candidate.word)
        }
        clearComposing(refreshUi = true)
    }

    private fun commitRawComposing() {
        val raw = composingBuffer.toString()
        if (raw.isEmpty()) return
        currentInputConnection?.commitText(raw, 1)
        resetAutoPhraseBuffer()
        clearComposing(refreshUi = true)
    }

    private fun recordAutoPhraseChunk(simplifiedWord: String) {
        val now = System.currentTimeMillis()
        if (now - lastAutoPhraseTs > AUTO_PHRASE_TIMEOUT_MS) {
            resetAutoPhraseBuffer()
        }
        lastAutoPhraseTs = now

        if (simplifiedWord.any { it.code !in 0x3400..0x9FFF }) {
            resetAutoPhraseBuffer()
            return
        }
        if (autoPhraseBuffer.length + simplifiedWord.length > 6) {
            resetAutoPhraseBuffer()
        }
        autoPhraseBuffer.append(simplifiedWord)
        autoPhraseChunks++
        if (autoPhraseChunks >= 2 && autoPhraseBuffer.length in 2..6) {
            val phrase = autoPhraseBuffer.toString()
            serviceScope.launch {
                engine.recordAutoPhrase(phrase)
            }
        }
    }

    private fun resetAutoPhraseBuffer() {
        autoPhraseBuffer.setLength(0)
        autoPhraseChunks = 0
        lastAutoPhraseTs = 0L
    }

    private fun clearComposing(refreshUi: Boolean) {
        queryGeneration.incrementAndGet()
        composingBuffer.setLength(0)
        displayComposing = ""
        currentCandidates = emptyList()
        candidatesExpanded = false
        rootView?.candidateMenuOverlay?.hide()
        if (refreshUi) {
            refreshToolbarAndPanel()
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
        refreshToolbarAndPanel()
        mainHandler.removeCallbacks(clearUndoRunnable)
        mainHandler.postDelayed(clearUndoRunnable, UNDO_DISPLAY_MS)
    }

    private fun clearUndoBuffer(refreshToolbar: Boolean) {
        mainHandler.removeCallbacks(clearUndoRunnable)
        val hadData = undoBuffer.isNotEmpty()
        undoBuffer.setLength(0)
        if (refreshToolbar && hadData) {
            refreshToolbarAndPanel()
        }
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
        if (composingBuffer.isNotEmpty()) {
            commitRawComposing()
            return
        }
        resetAutoPhraseBuffer()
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
        const val AUTO_PHRASE_TIMEOUT_MS = 8000L
    }
}
