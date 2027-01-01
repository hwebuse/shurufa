package io.github.hwebuse.shurufa.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.icu.text.BreakIterator
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.config.KeyboardPalette
import io.github.hwebuse.shurufa.config.KeyboardThemePreset
import io.github.hwebuse.shurufa.config.OneHandMode
import io.github.hwebuse.shurufa.data.ClipboardDbHelper
import io.github.hwebuse.shurufa.data.ClipboardFilter
import io.github.hwebuse.shurufa.data.FavoriteStickersDbHelper
import io.github.hwebuse.shurufa.engine.Candidate
import io.github.hwebuse.shurufa.engine.CandidateSource
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.engine.PredictionItem
import io.github.hwebuse.shurufa.engine.ShurufaEngine
import io.github.hwebuse.shurufa.engine.isTransientSuggestion
import io.github.hwebuse.shurufa.media.ApihzMediaProvider
import io.github.hwebuse.shurufa.media.ChineseBqbProvider
import io.github.hwebuse.shurufa.media.CustomMediaProvider
import io.github.hwebuse.shurufa.media.MediaCommitter
import io.github.hwebuse.shurufa.media.MediaItem
import io.github.hwebuse.shurufa.media.MediaResult
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import io.github.hwebuse.shurufa.ui.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 素键手机输入法核心服务（五拼混输 + 动态日期/时间 + OpenCC + 离线剪贴板 + 编辑面板 + Emoji/符号/搜图 + MIUI 适配 + 密码框隐私熔断）。
 */
class ShurufaInputMethodService :
    InputMethodService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: ImePreferences
    private lateinit var secureStore: SecurePrefsStore
    private lateinit var hapticHelper: HapticHelper
    private lateinit var engine: ShurufaEngine
    private lateinit var clipboardDb: ClipboardDbHelper
    private lateinit var favoriteStickersDb: FavoriteStickersDbHelper
    private lateinit var chineseBqbProvider: ChineseBqbProvider
    private lateinit var apihzProvider: ApihzMediaProvider
    private lateinit var customMediaProvider: CustomMediaProvider
    private var clipboardManager: ClipboardManager? = null
    private var clipboardListenerRegistered = false
    private var rootView: KeyboardRootView? = null
    private var activeMediaSearchJob: Job? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val queryGeneration = AtomicLong(0L)
    private val predictionGeneration = AtomicLong(0L)

    private var config: ImeConfig = ImeConfig()
    private var appliedThemePreset: KeyboardThemePreset? = null
    private val insetLoc = IntArray(2)
    private var fieldProfile: InputFieldClassifier.FieldProfile = InputFieldClassifier.classify(null)
    private var currentPanel: KeyboardRootView.PanelMode = KeyboardRootView.PanelMode.QWERTY
    private var shiftState: QwertyKeyboardView.ShiftState = QwertyKeyboardView.ShiftState.OFF

    // 搜图面板状态（仅用户主动打开并输入时才触发网络请求）
    private var searchInputActive: Boolean = false
    private val searchQueryBuffer = StringBuilder()
    private var activeMediaSourceId: String = MediaSearchPanelView.SOURCE_FAV
    private var currentMediaItems: List<MediaItem> = emptyList()
    private var mediaStatusMessage: String = "点击上方搜索框，或选快捷热词发起搜索（仅手动触发联网）"

    // 组词状态（仅内存瞬态；密码框熔断期间严禁使用）
    private val composingBuffer = StringBuilder()
    private var displayComposing: String = ""
    private var currentCandidates: List<Candidate> = emptyList()

    // 上屏后下一词联想瞬态（密码框熔断期间严禁使用或写入）
    private var currentPredictions: List<PredictionItem> = emptyList()
    private var lastCommittedWord: String = ""
    private var lastCommittedTs: Long = 0L

    // 自造词连选缓冲（连续拼选 2~6 个汉字后写入 user_freq，密码框严禁写入）
    private val autoPhraseBuffer = StringBuilder()
    private var autoPhraseChunks = 0
    private var lastAutoPhraseTs = 0L

    // 临时退格快删撤销缓冲（密码框熔断期间严禁写入！）
    private val undoBuffer = StringBuilder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clearUndoRunnable = Runnable { clearUndoBuffer(refreshToolbar = true) }

    // 仅在前台活跃焦点注册系统剪贴板监听（严禁轮询！）
    private val primaryClipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureClipboardIfAllowed(userInitiated = false)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ImePreferences(this)
        secureStore = SecurePrefsStore(this)
        hapticHelper = HapticHelper(this)
        engine = ShurufaEngine(this)
        clipboardDb = ClipboardDbHelper(this)
        favoriteStickersDb = FavoriteStickersDbHelper(this)
        chineseBqbProvider = ChineseBqbProvider(this, prefs)
        apihzProvider = ApihzMediaProvider(this, prefs, secureStore)
        customMediaProvider = CustomMediaProvider(this, prefs)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        config = prefs.load()
        prefs.registerListener(this)
        serviceScope.launch {
            engine.warmUp()
        }
    }

    override fun onDestroy() {
        cancelMediaNetworkWork()
        unregisterClipboardListener()
        mainHandler.removeCallbacks(clearUndoRunnable)
        clearUndoBuffer(refreshToolbar = false)
        clearComposing(refreshUi = false)
        resetAutoPhraseBuffer()
        prefs.unregisterListener(this)
        serviceScope.cancel()
        engineExecutor.shutdownNow()
        engine.close()
        clipboardDb.close()
        favoriteStickersDb.close()
        super.onDestroy()
    }

    /** 横屏不弹遮挡聊天的全屏白框 */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** 确保系统仅将键盘实际高度区域视为可触摸/遮挡区，上方内容完全可见可点 */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val root = rootView ?: return
        if (root.height > 0 && !isFullscreenMode) {
            root.getLocationInWindow(insetLoc)
            val top = insetLoc[1].coerceAtLeast(0)
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
        }
    }

    override fun onCreateInputView(): View {
        val root = KeyboardRootView(this)
        rootView = root
        appliedThemePreset = null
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
        if (!fieldProfile.isPassword) {
            registerClipboardListener()
        } else {
            unregisterClipboardListener()
        }
        syncViews()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelMediaNetworkWork()
        unregisterClipboardListener()
        rootView?.qwertyView?.cancelActiveTouches()
        rootView?.numericView?.cancelActiveTouches()
        rootView?.popupOverlay?.hide()
        rootView?.candidateMenuOverlay?.hide()
        rootView?.stickerActionOverlay?.hide()
        searchInputActive = false
        clearComposing(refreshUi = false)
        clearPredictions(resetPrevWord = true)
        clearUndoBuffer(refreshToolbar = false)
        resetAutoPhraseBuffer()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        appliedThemePreset = null
        rootView?.applyPalette(KeyboardPalette.fromContext(this, config.keyboardThemePreset))
        appliedThemePreset = config.keyboardThemePreset
        syncViews()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        // 忽略不影响键盘渲染与输入引擎的键（如最近 Emoji、更新检查时间戳/ETag、同步仓库地址等）
        if (key != null && (
                key == "recent_emojis" ||
                    key == "github_sync_repo" ||
                    key.startsWith("update_check_") ||
                    key.startsWith("last_update_check_") ||
                    key.startsWith("cached_rel_") ||
                    key == "skipped_update_tag" ||
                    key.startsWith("media_")
                )
        ) {
            return
        }
        config = prefs.load()
        if (effectiveChineseMode() && composingBuffer.isNotEmpty()) {
            triggerEngineQuery()
        }
        syncViews()
    }

    private fun registerClipboardListener() {
        if (clipboardListenerRegistered) return
        runCatching {
            clipboardManager?.addPrimaryClipChangedListener(primaryClipListener)
            clipboardListenerRegistered = true
        }
    }

    private fun unregisterClipboardListener() {
        if (!clipboardListenerRegistered) return
        runCatching {
            clipboardManager?.removePrimaryClipChangedListener(primaryClipListener)
        }
        clipboardListenerRegistered = false
    }

    private fun captureClipboardIfAllowed(userInitiated: Boolean) {
        if (fieldProfile.isPassword) {
            if (userInitiated) showHintToast("密码框已熔断，禁止读取剪贴板")
            return
        }
        val cm = clipboardManager ?: return
        runCatching {
            val desc = cm.primaryClipDescription
            if (desc == null) {
                if (userInitiated) showHintToast("系统剪贴板为空或已被权限拦截")
                return
            }
            val apiSensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)
            } else null
            val rawExtraSensitive = desc.extras?.getBoolean(ClipboardFilter.EXTRA_IS_SENSITIVE_KEY, false)
            if (ClipboardFilter.isSensitiveFlag(apiSensitive, rawExtraSensitive)) {
                if (userInitiated) showHintToast("已自动跳过敏感剪贴板条目")
                return
            }
            val clip = cm.primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!ClipboardFilter.shouldRecord(text, fieldProfile.isPassword, false)) {
                if (userInitiated) showHintToast("剪贴板中无可用文本")
                return
            }
            serviceScope.launch {
                clipboardDb.insertOrBump(text!!)
                if (userInitiated || currentPanel == KeyboardRootView.PanelMode.CLIPBOARD) {
                    reloadClipboardPanel()
                }
            }
        }.onFailure {
            if (userInitiated) {
                showHintToast("当前系统策略阻止了剪贴板读取")
            }
        }
    }

    private fun reloadClipboardPanel() {
        serviceScope.launch {
            val items = if (fieldProfile.isPassword) emptyList() else clipboardDb.listAll()
            withContext(Dispatchers.Main) {
                rootView?.clipboardPanelView?.updateItems(items, fieldProfile.isPassword)
            }
        }
    }

    private fun applyEditorInfo(info: EditorInfo?) {
        cancelMediaNetworkWork()
        fieldProfile = InputFieldClassifier.classify(info)
        currentPanel = when (fieldProfile.initialLayout) {
            InputFieldClassifier.LayoutMode.NUMERIC -> KeyboardRootView.PanelMode.NUMERIC
            InputFieldClassifier.LayoutMode.QWERTY -> KeyboardRootView.PanelMode.QWERTY
        }
        shiftState = QwertyKeyboardView.ShiftState.OFF
        searchInputActive = false
        clearComposing(refreshUi = false)
        clearPredictions(resetPrevWord = true)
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

    private fun basePanelMode(): KeyboardRootView.PanelMode =
        when (fieldProfile.initialLayout) {
            InputFieldClassifier.LayoutMode.NUMERIC -> KeyboardRootView.PanelMode.NUMERIC
            InputFieldClassifier.LayoutMode.QWERTY -> KeyboardRootView.PanelMode.QWERTY
        }

    private fun syncViews() {
        val root = rootView ?: return
        val landscape = isLandscapeNow()
        if (appliedThemePreset != config.keyboardThemePreset) {
            root.applyPalette(KeyboardPalette.fromContext(this, config.keyboardThemePreset))
            appliedThemePreset = config.keyboardThemePreset
        }
        root.applyLayoutConfig(config, landscape)
        root.showPanel(currentPanel)
        val activeComposing = !fieldProfile.isPassword && composingBuffer.isNotEmpty()
        root.toolbarView.updateState(
            inputMode = config.inputMode,
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount(),
            rawComposing = if (activeComposing) composingBuffer.toString() else "",
            displayComposing = if (activeComposing) displayComposing else "",
            candidates = if (activeComposing) currentCandidates else emptyList(),
            predictions = if (!fieldProfile.isPassword && config.nextWordPredictionEnabled && !activeComposing) currentPredictions else emptyList(),
            showWubiHint = config.showWubiReverseHint,
            expanded = currentPanel == KeyboardRootView.PanelMode.CANDIDATES,
            searchInputActive = searchInputActive && !fieldProfile.isPassword,
            searchQueryText = searchQueryBuffer.toString()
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
        root.candidatePanelView.setCandidates(if (activeComposing) currentCandidates else emptyList())
        root.clipboardPanelView.updateConfig(config, landscape)
        root.editPanelView.updateState(config, fieldProfile.actionLabel, landscape)
        root.emojiSymbolPanelView.updateConfig(config, landscape)
        root.mediaSearchPanelView.updateConfig(config, landscape)
        root.mediaSearchPanelView.setState(activeMediaSourceId, searchQueryBuffer.toString(), currentMediaItems, mediaStatusMessage)
    }

    private fun refreshToolbarAndPanel() {
        val root = rootView ?: return
        val activeComposing = !fieldProfile.isPassword && composingBuffer.isNotEmpty()
        if (!activeComposing && currentPanel == KeyboardRootView.PanelMode.CANDIDATES) {
            currentPanel = KeyboardRootView.PanelMode.QWERTY
        }
        root.showPanel(currentPanel)
        root.toolbarView.updateState(
            inputMode = config.inputMode,
            traditionalMode = config.traditionalMode,
            passwordMode = fieldProfile.isPassword,
            undoCharCount = currentUndoVisibleCharCount(),
            rawComposing = if (activeComposing) composingBuffer.toString() else "",
            displayComposing = if (activeComposing) displayComposing else "",
            candidates = if (activeComposing) currentCandidates else emptyList(),
            predictions = if (!fieldProfile.isPassword && config.nextWordPredictionEnabled && !activeComposing) currentPredictions else emptyList(),
            showWubiHint = config.showWubiReverseHint,
            expanded = currentPanel == KeyboardRootView.PanelMode.CANDIDATES,
            searchInputActive = searchInputActive && !fieldProfile.isPassword,
            searchQueryText = searchQueryBuffer.toString()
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
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentPanel = KeyboardRootView.PanelMode.EMOJI_SYMBOL
                root.emojiSymbolPanelView.openTab(
                    EmojiSymbolPanelView.PanelTab.EMOJI,
                    if (fieldProfile.isPassword) emptyList() else prefs.getRecentEmojis()
                )
                refreshToolbarAndPanel()
            }

            override fun onClipboardClicked() {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentPanel = KeyboardRootView.PanelMode.CLIPBOARD
                refreshToolbarAndPanel()
                reloadClipboardPanel()
            }

            override fun onEditPanelClicked() {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentPanel = KeyboardRootView.PanelMode.EDIT
                refreshToolbarAndPanel()
            }

            override fun onCycleInputMode() {
                if (fieldProfile.isPassword) return
                val next = when (config.inputMode) {
                    InputMode.MIXED -> InputMode.WUBI
                    InputMode.WUBI -> InputMode.PINYIN
                    InputMode.PINYIN -> InputMode.MIXED
                }
                prefs.setInputMode(next)
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                showHintToast("已切换为：${next.label}")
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
                if (candidate.source.isTransientSuggestion()) {
                    showHintToast("联想表情或动态日期/时间不可置顶或删除")
                    return
                }
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                root.candidateMenuOverlay.show(candidate)
            }

            override fun onToggleExpandCandidates() {
                currentPanel = if (currentPanel == KeyboardRootView.PanelMode.CANDIDATES) {
                    KeyboardRootView.PanelMode.QWERTY
                } else {
                    KeyboardRootView.PanelMode.CANDIDATES
                }
                refreshToolbarAndPanel()
            }

            override fun onPredictionSelected(item: PredictionItem) {
                commitPrediction(item)
            }

            override fun onPredictionLongPressed(item: PredictionItem) {
                val prev = lastCommittedWord
                if (fieldProfile.isPassword || prev.isEmpty()) return
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                serviceScope.launch {
                    engine.deleteNextWord(prev, item.simplified)
                    withContext(Dispatchers.Main) {
                        showHintToast("已重置联想「$prev → ${item.display}」")
                        triggerNextWordPrediction(prev)
                    }
                }
            }

            override fun onDismissPredictions() {
                clearPredictions(resetPrevWord = false)
                refreshToolbarAndPanel()
            }

            override fun onSearchSubmitClicked() {
                submitMediaSearch()
            }

            override fun onSearchCancelClicked() {
                searchInputActive = false
                if (composingBuffer.isNotEmpty()) clearComposing(refreshUi = false)
                openMediaPanel()
            }
        }

        root.candidatePanelView.listener = object : CandidatePanelView.Listener {
            override fun onCandidateSelected(candidate: Candidate) {
                commitCandidate(candidate)
            }

            override fun onCandidateLongPressed(candidate: Candidate) {
                if (candidate.source.isTransientSuggestion()) {
                    showHintToast("联想表情或动态日期/时间不可置顶或删除")
                    return
                }
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                root.candidateMenuOverlay.show(candidate)
            }

            override fun onClosePanel() {
                currentPanel = KeyboardRootView.PanelMode.QWERTY
                refreshToolbarAndPanel()
            }
        }

        root.clipboardPanelView.listener = object : ClipboardPanelView.Listener {
            override fun onClipSelected(text: String) {
                if (fieldProfile.isPassword) return
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = false)
                currentInputConnection?.commitText(text, 1)
            }

            override fun onClipPinToggled(id: Long) {
                serviceScope.launch {
                    clipboardDb.togglePin(id)
                    reloadClipboardPanel()
                }
            }

            override fun onClipDeleted(id: Long) {
                serviceScope.launch {
                    clipboardDb.deleteById(id)
                    reloadClipboardPanel()
                }
            }

            override fun onClearUnpinned() {
                serviceScope.launch {
                    clipboardDb.clearUnpinned()
                    reloadClipboardPanel()
                }
            }

            override fun onReadCurrentClipboard() {
                captureClipboardIfAllowed(userInitiated = true)
            }

            override fun onReturnToKeyboard() {
                currentPanel = basePanelMode()
                refreshToolbarAndPanel()
            }
        }

        root.editPanelView.listener = object : EditPanelView.Listener {
            override fun onEditAction(action: EditPanelView.Action) = handleEditAction(action)
            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey)
            }
            override fun onHapticTick() {
                hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)
            }
        }

        root.emojiSymbolPanelView.listener = object : EmojiSymbolPanelView.Listener {
            override fun onItemSelected(text: String, isEmoji: Boolean) {
                clearUndoBuffer(refreshToolbar = true)
                resetAutoPhraseBuffer()
                currentInputConnection?.commitText(text, 1)
                if (isEmoji && !fieldProfile.isPassword) {
                    prefs.recordRecentEmoji(text)
                    root.emojiSymbolPanelView.refreshRecentEmojis(prefs.getRecentEmojis())
                }
            }

            override fun onBackspaceTap() = deleteOneGrapheme(recordUndo = false)

            override fun onReturnToKeyboard() {
                currentPanel = KeyboardRootView.PanelMode.QWERTY
                refreshToolbarAndPanel()
            }

            override fun onOpenMediaSearch() {
                if (fieldProfile.isPassword) {
                    showHintToast("密码框已启用隐私熔断，禁止打开联网搜图")
                    return
                }
                openMediaPanel()
            }

            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey)
            }
        }

        root.mediaSearchPanelView.listener = object : MediaSearchPanelView.Listener {
            override fun onStartSearchInput() {
                if (fieldProfile.isPassword) return
                searchInputActive = true
                currentPanel = KeyboardRootView.PanelMode.QWERTY
                refreshToolbarAndPanel()
            }

            override fun onSourceSelected(sourceId: String) {
                activeMediaSourceId = sourceId
                if (sourceId == MediaSearchPanelView.SOURCE_FAV) {
                    loadFavoriteStickers()
                } else {
                    executeMediaSearch(searchQueryBuffer.toString(), sourceId, debounced = false)
                }
            }

            override fun onHotTagClicked(tag: String) {
                searchQueryBuffer.setLength(0)
                searchQueryBuffer.append(tag)
                if (activeMediaSourceId == MediaSearchPanelView.SOURCE_FAV) {
                    activeMediaSourceId = defaultEnabledMediaSourceId()
                }
                executeMediaSearch(tag, activeMediaSourceId, debounced = false)
            }

            override fun onRefreshIndexClicked() {
                if (activeMediaSourceId != ChineseBqbProvider.SOURCE_ID) return
                refreshChineseBqbIndex()
            }

            override fun onMediaClicked(item: MediaItem) {
                sendMediaItem(item)
            }

            override fun onMediaLongPressed(item: MediaItem) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = true)
                serviceScope.launch {
                    val fav = favoriteStickersDb.isFavorite(item.url)
                    withContext(Dispatchers.Main) {
                        root.stickerActionOverlay.show(item, fav)
                    }
                }
            }

            override fun onSwitchToEmoji() {
                cancelMediaNetworkWork()
                currentPanel = KeyboardRootView.PanelMode.EMOJI_SYMBOL
                root.emojiSymbolPanelView.openTab(
                    EmojiSymbolPanelView.PanelTab.EMOJI,
                    if (fieldProfile.isPassword) emptyList() else prefs.getRecentEmojis()
                )
                refreshToolbarAndPanel()
            }

            override fun onSwitchToSymbols() {
                cancelMediaNetworkWork()
                currentPanel = KeyboardRootView.PanelMode.EMOJI_SYMBOL
                root.emojiSymbolPanelView.openTab(
                    EmojiSymbolPanelView.PanelTab.SYMBOL,
                    if (fieldProfile.isPassword) emptyList() else prefs.getRecentEmojis()
                )
                refreshToolbarAndPanel()
            }

            override fun onReturnToKeyboard() {
                cancelMediaNetworkWork()
                searchInputActive = false
                currentPanel = KeyboardRootView.PanelMode.QWERTY
                refreshToolbarAndPanel()
            }
        }

        root.stickerActionOverlay.listener = object : StickerActionOverlayView.Listener {
            override fun onShare(item: MediaItem) {
                serviceScope.launch {
                    val media = MediaCommitter.downloadToCache(this@ShurufaInputMethodService, item.url)
                    withContext(Dispatchers.Main) {
                        if (media != null) {
                            MediaCommitter.shareImage(this@ShurufaInputMethodService, media, item.title)
                        } else {
                            showHintToast("图片下载失败，请检查网络审计日志或图源设置")
                        }
                    }
                }
            }

            override fun onSaveToGallery(item: MediaItem) {
                serviceScope.launch {
                    val media = MediaCommitter.downloadToCache(this@ShurufaInputMethodService, item.url)
                    val ok = media != null && MediaCommitter.saveToGallery(this@ShurufaInputMethodService, media)
                    withContext(Dispatchers.Main) {
                        showHintToast(if (ok) "已保存到相册 Pictures/Shurufa" else "保存失败，请稍后重试")
                    }
                }
            }

            override fun onToggleFavorite(item: MediaItem) {
                serviceScope.launch {
                    val nowFav = if (favoriteStickersDb.isFavorite(item.url)) {
                        favoriteStickersDb.remove(item.url)
                        false
                    } else {
                        favoriteStickersDb.addOrUpdate(item.url, item.title, item.sourceId)
                        true
                    }
                    withContext(Dispatchers.Main) {
                        showHintToast(if (nowFav) "已收藏到本地表情" else "已取消收藏")
                        if (activeMediaSourceId == MediaSearchPanelView.SOURCE_FAV) {
                            loadFavoriteStickers()
                        }
                    }
                }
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
                    if (text.length == 1 && text[0] in 'a'..'z' && shiftState == QwertyKeyboardView.ShiftState.OFF) {
                        handleChineseLetterInput(text[0])
                        return
                    }
                    if (text == " " && composingBuffer.isNotEmpty()) {
                        val first = currentCandidates.firstOrNull()
                        if (first != null) commitCandidate(first) else commitRawComposing()
                        return
                    }
                    if (composingBuffer.isNotEmpty()) {
                        val first = currentCandidates.firstOrNull()
                        if (first != null) commitCandidate(first) else commitRawComposing()
                    }
                }
                resetAutoPhraseBuffer()
                if (searchInputActive) {
                    searchQueryBuffer.append(text)
                    refreshToolbarAndPanel()
                    return
                }
                val ic = currentInputConnection ?: return
                if (config.autoPairChinesePunct && !fieldProfile.isPassword && effectiveChineseMode()) {
                    val paired = GraphemeUtils.pairedExpansion(text)
                    if (paired != null) {
                        ic.commitText(paired, 1)
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
                        return
                    }
                }
                ic.commitText(text, 1)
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
                    if (composingBuffer.isEmpty()) clearComposing(refreshUi = true) else triggerEngineQuery()
                } else if (searchInputActive && searchQueryBuffer.isNotEmpty()) {
                    val cp = Character.codePointBefore(searchQueryBuffer, searchQueryBuffer.length)
                    searchQueryBuffer.delete(searchQueryBuffer.length - Character.charCount(cp), searchQueryBuffer.length)
                    refreshToolbarAndPanel()
                } else {
                    resetAutoPhraseBuffer()
                    clearPredictions(resetPrevWord = true)
                    deleteOneGrapheme(recordUndo = false)
                    refreshToolbarAndPanel()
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
                if (composingBuffer.isNotEmpty()) clearComposing(refreshUi = true)
                resetAutoPhraseBuffer()
                beginBackspaceSwipeUndo()
            }

            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()

            override fun onCursorMove(deltaSteps: Int) {
                resetAutoPhraseBuffer()
                clearPredictions(resetPrevWord = true)
                moveCursor(deltaSteps)
                refreshToolbarAndPanel()
            }

            override fun onSwitchToNumeric() {
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentPanel = KeyboardRootView.PanelMode.NUMERIC
                refreshToolbarAndPanel()
            }

            override fun onSymbolPanelClicked() {
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                currentPanel = KeyboardRootView.PanelMode.EMOJI_SYMBOL
                root.emojiSymbolPanelView.openTab(
                    EmojiSymbolPanelView.PanelTab.SYMBOL,
                    if (fieldProfile.isPassword) emptyList() else prefs.getRecentEmojis()
                )
                refreshToolbarAndPanel()
            }

            override fun onToggleChineseMode() {
                if (fieldProfile.isPassword) {
                    showHintToast("密码框已启用隐私熔断，保持纯英文无联想模式")
                    return
                }
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                resetAutoPhraseBuffer()
                clearPredictions(resetPrevWord = true)
                prefs.setChineseMode(!config.chineseMode)
            }

            override fun onShowImePicker() {
                if (composingBuffer.isNotEmpty()) commitRawComposing()
                clearPredictions(resetPrevWord = false)
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.showInputMethodPicker()
            }

            override fun onEnterPressed() = handleEnterAction()

            override fun onKeyPopupShow(centerXInKeyboard: Float, topYInKeyboard: Float, label: String, highlight: Boolean) {
                root.showKeyPopup(root.qwertyView, centerXInKeyboard, topYInKeyboard, label, highlight)
            }

            override fun onKeyPopupHide() {
                root.popupOverlay.hide()
            }

            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey, config.systemHapticMode, root.qwertyView)
            }

            override fun onHapticTick() {
                hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs, config.systemHapticMode, root.qwertyView)
            }
        }

        root.numericView.listener = object : NumericKeyboardView.Listener {
            override fun onCommitText(text: String) {
                clearUndoBuffer(refreshToolbar = true)
                resetAutoPhraseBuffer()
                if (searchInputActive) {
                    searchQueryBuffer.append(text)
                    refreshToolbarAndPanel()
                    return
                }
                val ic = currentInputConnection ?: return
                if (config.autoPairChinesePunct && !fieldProfile.isPassword && effectiveChineseMode()) {
                    val paired = GraphemeUtils.pairedExpansion(text)
                    if (paired != null) {
                        ic.commitText(paired, 1)
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
                        return
                    }
                }
                ic.commitText(text, 1)
            }

            override fun onBackspaceTap() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceRepeat() = deleteOneGrapheme(recordUndo = false)
            override fun onBackspaceSwipeStart() = beginBackspaceSwipeUndo()
            override fun onBackspaceSwipeStep() = deleteOneGrapheme(recordUndo = true)
            override fun onBackspaceSwipeEnd() = finishBackspaceSwipeUndo()

            override fun onReturnToQwerty() {
                currentPanel = KeyboardRootView.PanelMode.QWERTY
                refreshToolbarAndPanel()
            }

            override fun onEnterPressed() = handleEnterAction()

            override fun onHaptic(isFunctionKey: Boolean) {
                hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey, config.systemHapticMode, root.numericView)
            }

            override fun onHapticTick() {
                hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs, config.systemHapticMode, root.numericView)
            }
        }
    }

    private fun handleEditAction(action: EditPanelView.Action) {
        val ic = currentInputConnection ?: return
        resetAutoPhraseBuffer()
        when (action) {
            EditPanelView.Action.SELECT_ALL -> ic.performContextMenuAction(android.R.id.selectAll)
            EditPanelView.Action.COPY -> ic.performContextMenuAction(android.R.id.copy)
            EditPanelView.Action.CUT -> ic.performContextMenuAction(android.R.id.cut)
            EditPanelView.Action.PASTE -> ic.performContextMenuAction(android.R.id.paste)
            EditPanelView.Action.CLEAR_ALL -> {
                ic.performContextMenuAction(android.R.id.selectAll)
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
            EditPanelView.Action.HOME -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            EditPanelView.Action.END -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            EditPanelView.Action.UP -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            EditPanelView.Action.DOWN -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            EditPanelView.Action.LEFT -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            EditPanelView.Action.RIGHT -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            EditPanelView.Action.BACKSPACE -> deleteOneGrapheme(recordUndo = false)
            EditPanelView.Action.RETURN_KEYBOARD -> {
                currentPanel = basePanelMode()
                refreshToolbarAndPanel()
            }
            EditPanelView.Action.ENTER -> handleEnterAction()
        }
    }

    private fun handleChineseLetterInput(ch: Char) {
        val options = config.toQueryOptions()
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

        if (composingBuffer.length >= 24) return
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
        if (searchInputActive) {
            searchQueryBuffer.append(candidate.displayWord)
            hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)
            clearComposing(refreshUi = true)
            return
        }
        val ic = currentInputConnection ?: return
        ic.commitText(candidate.displayWord, 1)
        hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)

        if (!fieldProfile.isPassword && !candidate.source.isTransientSuggestion()) {
            val now = System.currentTimeMillis()
            val prevWord = if (now - lastCommittedTs <= NEXT_WORD_TIMEOUT_MS) lastCommittedWord else ""
            serviceScope.launch {
                engine.recordSelection(candidate)
                if (prevWord.isNotEmpty()) {
                    engine.recordNextWord(prevWord, candidate.word)
                }
            }
            recordAutoPhraseChunk(candidate.word)
            lastCommittedWord = candidate.word
            lastCommittedTs = now
            clearComposing(refreshUi = true)
            if (config.nextWordPredictionEnabled) {
                triggerNextWordPrediction(candidate.word)
            } else {
                clearPredictions(resetPrevWord = false)
            }
        } else {
            if (candidate.source.isTransientSuggestion()) {
                resetAutoPhraseBuffer()
                clearPredictions(resetPrevWord = true)
            }
            clearComposing(refreshUi = true)
        }
    }

    private fun commitPrediction(item: PredictionItem) {
        if (fieldProfile.isPassword || searchInputActive) return
        val ic = currentInputConnection ?: return
        ic.commitText(item.display, 1)
        hapticHelper.performTick(config.hapticEnabled, config.hapticDurationMs)

        val now = System.currentTimeMillis()
        val prevWord = if (now - lastCommittedTs <= NEXT_WORD_TIMEOUT_MS) lastCommittedWord else ""
        serviceScope.launch {
            if (prevWord.isNotEmpty()) {
                engine.recordNextWord(prevWord, item.simplified)
            }
        }
        recordAutoPhraseChunk(item.simplified)
        lastCommittedWord = item.simplified
        lastCommittedTs = now
        if (config.nextWordPredictionEnabled) {
            triggerNextWordPrediction(item.simplified)
        } else {
            clearPredictions(resetPrevWord = false)
            refreshToolbarAndPanel()
        }
    }

    private fun triggerNextWordPrediction(prevSimplified: String) {
        if (fieldProfile.isPassword || !config.nextWordPredictionEnabled || !effectiveChineseMode()) {
            clearPredictions(resetPrevWord = false)
            return
        }
        val gen = predictionGeneration.incrementAndGet()
        val trad = config.traditionalMode
        engineExecutor.execute {
            engine.warmUp()
            val preds = engine.predictNextWords(prevSimplified, trad, limit = 14)
            mainHandler.post {
                if (gen != predictionGeneration.get()) return@post
                if (fieldProfile.isPassword || composingBuffer.isNotEmpty() || searchInputActive) return@post
                currentPredictions = preds
                refreshToolbarAndPanel()
            }
        }
    }

    private fun clearPredictions(resetPrevWord: Boolean) {
        predictionGeneration.incrementAndGet()
        currentPredictions = emptyList()
        if (resetPrevWord) {
            lastCommittedWord = ""
            lastCommittedTs = 0L
        }
    }

    private fun commitRawComposing() {
        val raw = composingBuffer.toString()
        if (raw.isEmpty()) return
        if (searchInputActive) {
            searchQueryBuffer.append(raw)
            clearComposing(refreshUi = true)
            return
        }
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
        if (currentPanel == KeyboardRootView.PanelMode.CANDIDATES) {
            currentPanel = KeyboardRootView.PanelMode.QWERTY
        }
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

        val before = ic.getTextBeforeCursor(16, 0)?.toString().orEmpty()
        if (before.isEmpty()) {
            if (!recordUndo) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
            return
        }
        // 成对空标点退格同步删除右半（如 （|） -> 删除后为空）
        if (!recordUndo && config.autoPairChinesePunct && !fieldProfile.isPassword && before.isNotEmpty()) {
            val afterOne = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
            val beforeOne = before.takeLast(1)
            if (GraphemeUtils.isEmptyPairAroundCursor(beforeOne, afterOne)) {
                ic.deleteSurroundingText(1, 1)
                return
            }
        }
        val startIdx = GraphemeUtils.lastGraphemeStart(before) { text, endOffset ->
            val it = BreakIterator.getCharacterInstance()
            it.setText(text)
            it.preceding(endOffset)
        }
        val charCount = (before.length - startIdx).coerceAtLeast(1)
        val deletedChunk = before.substring(startIdx)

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
        if (searchInputActive) {
            submitMediaSearch()
            return
        }
        resetAutoPhraseBuffer()
        clearPredictions(resetPrevWord = true)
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

    private fun defaultEnabledMediaSourceId(): String = when {
        config.chineseBqbEnabled -> ChineseBqbProvider.SOURCE_ID
        config.apihzEnabled -> ApihzMediaProvider.SOURCE_ID
        config.customSourceEnabled -> CustomMediaProvider.SOURCE_ID
        else -> MediaSearchPanelView.SOURCE_FAV
    }

    private fun openMediaPanel() {
        currentPanel = KeyboardRootView.PanelMode.MEDIA_SEARCH
        refreshToolbarAndPanel()
        if (activeMediaSourceId == MediaSearchPanelView.SOURCE_FAV) {
            loadFavoriteStickers()
        } else {
            rootView?.mediaSearchPanelView?.setState(
                activeMediaSourceId,
                searchQueryBuffer.toString(),
                currentMediaItems,
                mediaStatusMessage
            )
        }
    }

    private fun submitMediaSearch() {
        searchInputActive = false
        if (activeMediaSourceId == MediaSearchPanelView.SOURCE_FAV) {
            activeMediaSourceId = defaultEnabledMediaSourceId()
        }
        currentPanel = KeyboardRootView.PanelMode.MEDIA_SEARCH
        refreshToolbarAndPanel()
        if (activeMediaSourceId == MediaSearchPanelView.SOURCE_FAV) {
            loadFavoriteStickers()
        } else {
            executeMediaSearch(searchQueryBuffer.toString(), activeMediaSourceId, debounced = true)
        }
    }

    private fun loadFavoriteStickers() {
        cancelMediaNetworkWork()
        serviceScope.launch {
            val favs = favoriteStickersDb.listActive().map {
                MediaItem(it.url, it.title, it.sourceId)
            }
            withContext(Dispatchers.Main) {
                currentMediaItems = favs
                mediaStatusMessage = if (favs.isEmpty()) {
                    "暂无本地收藏。搜图后长按任意表情可收藏到本地。"
                } else {
                    "本地收藏 ${favs.size} 张"
                }
                rootView?.mediaSearchPanelView?.setState(
                    MediaSearchPanelView.SOURCE_FAV,
                    searchQueryBuffer.toString(),
                    favs,
                    mediaStatusMessage
                )
            }
        }
    }

    private fun executeMediaSearch(keyword: String, sourceId: String, debounced: Boolean) {
        if (fieldProfile.isPassword) return
        activeMediaSearchJob?.cancel()
        mediaStatusMessage = "正在搜索「${keyword.ifEmpty { "热门" }}」…"
        currentMediaItems = emptyList()
        rootView?.mediaSearchPanelView?.setState(sourceId, keyword, emptyList(), mediaStatusMessage)

        activeMediaSearchJob = serviceScope.launch {
            if (debounced) delay(500L)
            val result = when (sourceId) {
                ChineseBqbProvider.SOURCE_ID -> chineseBqbProvider.search(keyword)
                ApihzMediaProvider.SOURCE_ID -> apihzProvider.search(keyword)
                CustomMediaProvider.SOURCE_ID -> customMediaProvider.search(keyword)
                else -> MediaResult.Error("当前图源未启用，请在设置页开启")
            }
            withContext(Dispatchers.Main) {
                when (result) {
                    is MediaResult.Success -> {
                        currentMediaItems = result.items
                        mediaStatusMessage = result.notice.orEmpty()
                    }
                    is MediaResult.Error -> {
                        currentMediaItems = emptyList()
                        mediaStatusMessage = result.message
                    }
                }
                rootView?.mediaSearchPanelView?.setState(
                    sourceId,
                    keyword,
                    currentMediaItems,
                    mediaStatusMessage
                )
            }
        }
    }

    private fun refreshChineseBqbIndex() {
        if (fieldProfile.isPassword) return
        activeMediaSearchJob?.cancel()
        mediaStatusMessage = "正在拉取最新 ChineseBQB 索引…"
        rootView?.mediaSearchPanelView?.setState(
            ChineseBqbProvider.SOURCE_ID,
            searchQueryBuffer.toString(),
            emptyList(),
            mediaStatusMessage
        )
        activeMediaSearchJob = serviceScope.launch {
            val result = chineseBqbProvider.refreshIndex()
            withContext(Dispatchers.Main) {
                when (result) {
                    is MediaResult.Success -> {
                        currentMediaItems = result.items
                        mediaStatusMessage = result.notice.orEmpty()
                    }
                    is MediaResult.Error -> {
                        currentMediaItems = emptyList()
                        mediaStatusMessage = result.message
                    }
                }
                rootView?.mediaSearchPanelView?.setState(
                    ChineseBqbProvider.SOURCE_ID,
                    searchQueryBuffer.toString(),
                    currentMediaItems,
                    mediaStatusMessage
                )
            }
        }
    }

    private fun sendMediaItem(item: MediaItem) {
        if (fieldProfile.isPassword) return
        hapticHelper.performKeyTap(config.hapticEnabled, config.hapticDurationMs, isFunctionKey = false)
        showHintToast("正在发送表情…")
        serviceScope.launch {
            val media = MediaCommitter.downloadToCache(this@ShurufaInputMethodService, item.url)
            withContext(Dispatchers.Main) {
                if (media == null) {
                    showHintToast("图片下载失败，可在设置页查看网络审计日志")
                    return@withContext
                }
                when (MediaCommitter.commitToInput(
                    this@ShurufaInputMethodService,
                    currentInputConnection,
                    currentInputEditorInfo,
                    media,
                    item.title
                )) {
                    MediaCommitter.CommitOutcome.COMMITTED_DIRECT -> Unit
                    MediaCommitter.CommitOutcome.COPIED_TO_CLIPBOARD ->
                        showHintToast("已复制图片，点击输入框粘贴")
                    MediaCommitter.CommitOutcome.FAILED ->
                        showHintToast("当前应用不支持直接发送，可长按使用系统分享")
                }
            }
        }
    }

    private fun cancelMediaNetworkWork() {
        activeMediaSearchJob?.cancel()
        activeMediaSearchJob = null
        rootView?.mediaSearchPanelView?.cancelPendingLoads()
        ShurufaHttpClient.cancelAllInFlight()
    }

    private fun showHintToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val UNDO_DISPLAY_MS = 3000L
        const val AUTO_PHRASE_TIMEOUT_MS = 8000L
        const val NEXT_WORD_TIMEOUT_MS = 12_000L
    }
}
