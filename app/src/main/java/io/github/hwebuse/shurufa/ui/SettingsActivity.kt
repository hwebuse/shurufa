package io.github.hwebuse.shurufa.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.BuildConfig
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.config.OneHandMode
import io.github.hwebuse.shurufa.data.BaseDictHelper
import io.github.hwebuse.shurufa.data.NetworkAuditEntry
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.ime.HapticHelper
import io.github.hwebuse.shurufa.ime.SwipeSymbolMap
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import io.github.hwebuse.shurufa.sync.GitHubSyncManager
import io.github.hwebuse.shurufa.ui.theme.ShurufaTheme
import io.github.hwebuse.shurufa.update.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Jetpack Compose (Material 3) 设置与测试页。
 * 遵循隐私铁律：零第三方统计/联网依赖，跟随系统深浅色模式。
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var prefs: ImePreferences
    private lateinit var hapticHelper: HapticHelper
    private var imeEnabledState = mutableStateOf(false)
    private var imeDefaultState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = ImePreferences(this)
        hapticHelper = HapticHelper(this)
        refreshImeStatus()

        setContent {
            ShurufaTheme {
                var config by remember { mutableStateOf(prefs.load()) }
                val imeEnabled by imeEnabledState
                val imeDefault by imeDefaultState
                SettingsScreen(
                    config = config,
                    imeEnabled = imeEnabled,
                    imeDefault = imeDefault,
                    onConfigUpdate = { updater ->
                        updater()
                        config = prefs.load()
                    },
                    prefs = prefs,
                    hapticHelper = hapticHelper,
                    onOpenImeSettings = { openImeSettings() },
                    onShowImePicker = { showImePicker() },
                    onOpenPowerSettings = { openMiuiPowerOrDetails() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshImeStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshImeStatus()
    }

    private fun refreshImeStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imeEnabledState.value = imm?.enabledInputMethodList?.any { it.packageName == packageName } == true
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        imeDefaultState.value = defaultIme.startsWith("$packageName/")
    }

    private fun openImeSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
    }

    private fun showImePicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    private fun openMiuiPowerOrDetails() {
        // 优先尝试 MIUI / HyperOS 省电策略页，失败则优雅回退到标准应用详情页
        val openedMiui = runCatching {
            val intent = Intent("miui.intent.action.POWER_HIDE_MODE_APP_LIST").apply {
                putExtra("package_name", packageName)
                putExtra("package_label", getString(io.github.hwebuse.shurufa.R.string.app_name))
            }
            startActivity(intent)
        }.isSuccess
        if (!openedMiui) {
            runCatching {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    config: ImeConfig,
    imeEnabled: Boolean,
    imeDefault: Boolean,
    onConfigUpdate: (() -> Unit) -> Unit,
    prefs: ImePreferences,
    hapticHelper: HapticHelper,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onOpenPowerSettings: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabTitles = remember { listOf("输入", "外观", "联网", "系统") }
    val scrollInput = rememberScrollState()
    val scrollLook = rememberScrollState()
    val scrollNet = rememberScrollState()
    val scrollSystem = rememberScrollState()
    val currentScroll = when (selectedTab) {
        0 -> scrollInput
        1 -> scrollLook
        2 -> scrollNet
        else -> scrollSystem
    }

    var editingKey by remember { mutableStateOf<Char?>(null) }
    var showClearUserDictDialog by remember { mutableStateOf(false) }
    var showAuditDialog by remember { mutableStateOf(false) }
    var auditLogs by remember { mutableStateOf<List<NetworkAuditEntry>>(emptyList()) }
    var mediaCacheText by remember { mutableStateOf("计算中…") }
    var dictSummary by remember { mutableStateOf("正在读取本地词库信息…") }
    var userEntryCount by remember { mutableIntStateOf(0) }
    var nextWordCount by remember { mutableIntStateOf(0) }
    var customPhrases by remember { mutableStateOf<List<UserDictHelper.CustomPhraseRecord>>(emptyList()) }
    var showCustomPhrasesDialog by remember { mutableStateOf(false) }
    var newPhraseAbbr by remember { mutableStateOf("") }
    var newPhraseContent by remember { mutableStateOf("") }
    var phraseError by remember { mutableStateOf("") }
    var normalTestText by remember { mutableStateOf("") }
    var passwordTestText by remember { mutableStateOf("") }
    var numberTestText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secureStore = remember { SecurePrefsStore(context) }
    var apihzId by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_ID).orEmpty()) }
    var apihzKey by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_KEY).orEmpty()) }
    var bqbProxy by remember { mutableStateOf(config.chineseBqbProxyPrefix) }
    var customUrl by remember { mutableStateOf(config.customSourceUrl) }
    var customPath by remember { mutableStateOf(config.customSourceJsonPath) }
    var extraHosts by remember { mutableStateOf(config.extraImageHosts) }
    var githubPat by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_GITHUB_PAT).orEmpty()) }
    var syncPassphrase by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE).orEmpty()) }
    var syncStatus by remember { mutableStateOf("仅手动触发同步；绝不同步普通剪贴板与密钥") }
    var syncBusy by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("当前版本 v${BuildConfig.VERSION_NAME}（仅手动检查）") }
    var latestRelease by remember { mutableStateOf<AppUpdater.ReleaseInfo?>(null) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var updateBusy by remember { mutableStateOf(false) }
    val syncManager = remember { GitHubSyncManager(context, prefs, secureStore) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val base = BaseDictHelper(context)
            val user = UserDictHelper(context)
            val meta = base.readMetaSummary()
            val count = user.countActiveEntries()
            val nwCount = user.countNextWordEntries()
            val phrases = user.listActiveCustomPhrases()
            base.close()
            user.close()
            val wubi = meta["wubi_count"] ?: "-"
            val py = meta["pinyin_count"] ?: "-"
            val rev = meta["reverse_count"] ?: "-"
            val cacheBytes = ShurufaHttpClient.getMediaCacheBytes(context)
            val cacheMb = String.format(Locale.US, "%.2f MB / 50.00 MB", cacheBytes / (1024.0 * 1024.0))
            arrayOf("五笔86: $wubi 条 · 全拼: $py 条 · 反查: $rev 条", count, cacheMb, phrases, nwCount)
        }.let { arr ->
            dictSummary = arr[0] as String
            userEntryCount = arr[1] as Int
            mediaCacheText = arr[2] as String
            @Suppress("UNCHECKED_CAST")
            customPhrases = arr[3] as List<UserDictHelper.CustomPhraseRecord>
            nextWordCount = arr[4] as Int
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Shurufa 输入法设置", fontWeight = FontWeight.SemiBold)
                        Text(
                            "v${BuildConfig.VERSION_NAME} · 纯 Kotlin 开源离线版",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                tabTitles.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal) }
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(currentScroll)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            if (selectedTab == 0) {
            // 1. MIUI 14 / HyperOS 首次引导页（已就绪时折叠为紧凑单行状态栏，保留「切换输入法」与「省电」）
            if (imeEnabled && imeDefault) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "✅ 默认输入法",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onShowImePicker,
                                    modifier = Modifier.height(30.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                ) {
                                    Text("切换输入法", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                                TextButton(
                                    onClick = onOpenPowerSettings,
                                    modifier = Modifier.heightIn(min = 30.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("省电", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                        Text(
                            "提示：打字时长按键盘「中/En」或「空格」也可随时切到其它输入法",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                SectionCard(title = "首次启用与 MIUI 14 省电引导") {
                    Text(
                        "状态自检：${if (imeEnabled) "✅ 已启用" else "⬜ 未启用"}  ·  ${if (imeDefault) "✅ 已设为默认" else "⬜ 未设为默认"}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "依次完成启用与切换；红米 MIUI 14 / HyperOS 请将省电策略设为「无限制」。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onOpenImeSettings,
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(if (imeEnabled) "✓ 1. 已启用" else "1. 启用输入法", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onShowImePicker,
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(if (imeDefault) "✓ 2. 已默认" else "2. 切换输入法", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onOpenPowerSettings,
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("3. 省电策略设为「无限制」", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }

            // 1.5 输入引擎与词库（86五笔 + 全拼混输 + 动态调频 + OpenCC）
            SectionCard(title = "输入引擎与本地词库") {
                Text("输入模式", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    InputMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = config.inputMode == mode,
                            onClick = { onConfigUpdate { prefs.setInputMode(mode) } },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = InputMode.entries.size
                            )
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    title = "五笔一级简码保护（25字）",
                    subtitle = "锁定 a~y 一级简码首选位置，避免打乱盲打肌肉记忆",
                    checked = config.protectLevel1ShortCode,
                    onCheckedChange = { onConfigUpdate { prefs.setProtectLevel1ShortCode(it) } }
                )
                SwitchRow(
                    title = "五笔二级简码保护",
                    subtitle = "保持常用 2 码五笔基础权重首位不被调频顶掉",
                    checked = config.protectLevel2ShortCode,
                    onCheckedChange = { onConfigUpdate { prefs.setProtectLevel2ShortCode(it) } }
                )
                SwitchRow(
                    title = "防冲突四码自动上屏",
                    subtitle = "满 4 码、五笔唯一命中且非合法拼音前缀时才自动上屏",
                    checked = config.autoCommit4Code,
                    onCheckedChange = { onConfigUpdate { prefs.setAutoCommit4Code(it) } }
                )
                SwitchRow(
                    title = "五码顶字上屏",
                    subtitle = "满 4 码后按第 5 键（非拼音延续）自动上屏首选并起新码",
                    checked = config.pushCommit5Code,
                    onCheckedChange = { onConfigUpdate { prefs.setPushCommit5Code(it) } }
                )
                SwitchRow(
                    title = "拼音候选显示 86 五笔编码反查",
                    subtitle = "在候选字下方小字提示其五笔编码",
                    checked = config.showWubiReverseHint,
                    onCheckedChange = { onConfigUpdate { prefs.setShowWubiReverseHint(it) } }
                )
                SwitchRow(
                    title = "上屏后显示下一词联想（离线学习排序）",
                    subtitle = "打完字后推荐后续词，按本地使用次数动态重排（密码框禁用）",
                    checked = config.nextWordPredictionEnabled,
                    onCheckedChange = { onConfigUpdate { prefs.setNextWordPredictionEnabled(it) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(dictSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("用户调频 / 自造词：$userEntryCount 条 · 联想学习：$nextWordCount 条 · 自定义短语：${customPhrases.size} 条", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "造词：① 连选 2~6 字自动记忆；② 手动添加「编码 → 内容」置顶短语。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            phraseError = ""
                            showCustomPhrasesDialog = true
                        },
                        modifier = Modifier.weight(1f).height(34.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("自定义短语/造词", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showClearUserDictDialog = true },
                        modifier = Modifier.weight(1f).height(34.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("清空词频与联想", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }

            } // end tab 0 (输入)

            if (selectedTab == 1) {
            // 2. 键盘高度与底部手势安全区实时预览
            SectionCard(title = "键盘高度与全面屏底部安全区（实时预览）") {
                KeyboardSizePreview(
                    heightScalePercent = config.heightScalePercent,
                    bottomPaddingExtraDp = config.bottomPaddingExtraDp,
                    oneHandMode = config.oneHandMode
                )
                Spacer(Modifier.height(12.dp))

                Text(
                    "键盘总高度缩放：${config.heightScalePercent}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = config.heightScalePercent.toFloat(),
                    onValueChange = { v ->
                        onConfigUpdate { prefs.setHeightScalePercent(v.roundToInt()) }
                    },
                    valueRange = 80f..130f,
                    steps = 49
                )

                Text(
                    "底部安全区额外抬高：${config.bottomPaddingExtraDp} dp",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "在 MIUI 14 全面屏手势条上方额外留白（0dp ~ 48dp），防止误触底部返回桌面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = config.bottomPaddingExtraDp.toFloat(),
                    onValueChange = { v ->
                        onConfigUpdate { prefs.setBottomPaddingExtraDp(v.roundToInt()) }
                    },
                    valueRange = 0f..48f,
                    steps = 47
                )

                Spacer(Modifier.height(4.dp))
                Text("单手模式", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    OneHandMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = config.oneHandMode == mode,
                            onClick = { onConfigUpdate { prefs.setOneHandMode(mode) } },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = OneHandMode.entries.size
                            )
                        ) {
                            Text(mode.label)
                        }
                    }
                }
            }

            // 3. 触感与交互设置
            SectionCard(title = "触感反馈与手势微调") {
                SwitchRow(
                    title = "按键线性马达震动",
                    subtitle = "区分字母键与功能键震感（Redmi Note 9 Pro 友好）",
                    checked = config.hapticEnabled,
                    onCheckedChange = { checked ->
                        onConfigUpdate { prefs.setHapticEnabled(checked) }
                        if (checked) hapticHelper.performKeyTap(true, config.hapticDurationMs, false)
                    }
                )
                if (config.hapticEnabled) {
                    Text(
                        "震动强度：${config.hapticDurationMs} ms",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = config.hapticDurationMs.toFloat(),
                        onValueChange = { v ->
                            onConfigUpdate { prefs.setHapticDurationMs(v.roundToInt()) }
                        },
                        onValueChangeFinished = {
                            hapticHelper.performKeyTap(true, config.hapticDurationMs, false)
                        },
                        valueRange = 5f..30f,
                        steps = 24
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    "上滑触发灵敏度：${config.swipeUpThresholdDp} dp",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "数值越小越灵敏；越大越不易误触。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = config.swipeUpThresholdDp.toFloat(),
                    onValueChange = { v ->
                        onConfigUpdate { prefs.setSwipeUpThresholdDp(v.roundToInt()) }
                    },
                    valueRange = 14f..40f,
                    steps = 25
                )

                SwitchRow(
                    title = "键帽字母常驻大写（百度风格）",
                    subtitle = "关闭后随 Shift 状态动态切换大小写显示（不影响实际输出）",
                    checked = config.uppercaseKeycaps,
                    onCheckedChange = { onConfigUpdate { prefs.setUppercaseKeycaps(it) } }
                )
                SwitchRow(
                    title = "键帽显示上滑数字/符号提示",
                    subtitle = "关闭后键盘外观更简洁",
                    checked = config.showSwipeHints,
                    onCheckedChange = { onConfigUpdate { prefs.setShowSwipeHints(it) } }
                )
                SwitchRow(
                    title = "按键悬浮气泡预览",
                    subtitle = "上滑触发时高亮显示对应数字/符号",
                    checked = config.showKeyPopup,
                    onCheckedChange = { onConfigUpdate { prefs.setShowKeyPopup(it) } }
                )
            }

            // 4. 上滑符号映射自定义（参考百度输入法默认布局）
            SectionCard(title = "上滑符号映射（点击任意键帽自定义）") {
                Text(
                    "已对齐百度手机输入法 26 键布局（第二排 ～ @ # $ % & * ( )，第三排 ' 、 - _ ： ； `；空格左为「，/！」、右为「。/？」合一键）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                SymbolMappingRow(
                    label = "第二排 A–L",
                    keys = SwipeSymbolMap.ROW_2_KEYS,
                    symbolMap = config.swipeSymbolMap,
                    onKeyClick = { editingKey = it }
                )
                Spacer(Modifier.height(8.dp))
                SymbolMappingRow(
                    label = "第三排 Z–M",
                    keys = SwipeSymbolMap.ROW_3_KEYS,
                    symbolMap = config.swipeSymbolMap,
                    onKeyClick = { editingKey = it }
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { onConfigUpdate { prefs.resetSwipeSymbols() } }) {
                        Text("恢复默认映射")
                    }
                }
            }

            } // end tab 1 (外观)

            if (selectedTab == 2) {
            // 5. 联网搜图 / 表情包与网络审计（阶段 4）
            SectionCard(title = "表情包搜图与网络透明审计") {
                Text(
                    "打字全程 100% 离线，仅在主动打开「搜图」面板发起搜索时联网；所有请求受 OkHttp 域名白名单（含重定向校验）与本地审计日志强制管控。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                SwitchRow(
                    title = "启用 ChineseBQB 开源表情索引",
                    subtitle = "本地离线匹配关键词（搜索词绝不上传第三方）",
                    checked = config.chineseBqbEnabled,
                    onCheckedChange = { onConfigUpdate { prefs.setChineseBqbEnabled(it) } }
                )
                if (config.chineseBqbEnabled) {
                    OutlinedTextField(
                        value = bqbProxy,
                        onValueChange = { bqbProxy = it },
                        label = { Text("可选加速代理前缀（如 https://ghproxy.net）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { onConfigUpdate { prefs.setChineseBqbProxyPrefix(bqbProxy) } }) {
                        Text("保存代理前缀")
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                SwitchRow(
                    title = "启用接口盒子 (cn.apihz.cn)",
                    subtitle = "国内免费中文表情包源（内置 10 次/分钟防抖限流）",
                    checked = config.apihzEnabled,
                    onCheckedChange = { onConfigUpdate { prefs.setApihzEnabled(it) } }
                )
                if (config.apihzEnabled) {
                    val channels = listOf("official" to "官方库", "baidu" to "百度通道", "sogou" to "搜狗通道")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        channels.forEachIndexed { idx, (code, label) ->
                            SegmentedButton(
                                selected = config.apihzChannel == code,
                                onClick = { onConfigUpdate { prefs.setApihzChannel(code) } },
                                shape = SegmentedButtonDefaults.itemShape(idx, channels.size)
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = apihzId,
                        onValueChange = { apihzId = it },
                        label = { Text("接口盒子 ID（Android Keystore 加密存储）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = apihzKey,
                        onValueChange = { apihzKey = it },
                        label = { Text("接口盒子 Key（加密存储，审计日志自动脱敏）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = {
                        secureStore.putSecret(SecurePrefsStore.SECRET_APIHZ_ID, apihzId.trim())
                        secureStore.putSecret(SecurePrefsStore.SECRET_APIHZ_KEY, apihzKey.trim())
                    }) {
                        Text("安全保存凭据")
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                SwitchRow(
                    title = "启用自定义 REST / JSON 索引源",
                    subtitle = "URL 支持 {query} 与 {page} 占位符",
                    checked = config.customSourceEnabled,
                    onCheckedChange = { onConfigUpdate { prefs.setCustomSourceEnabled(it) } }
                )
                if (config.customSourceEnabled) {
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("自定义 URL 模板") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = customPath,
                        onValueChange = { customPath = it },
                        label = { Text("图片数组 JSON 路径（如 res 或 data[].url）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SwitchRow(
                        title = "允许该自定义域名使用 HTTP",
                        subtitle = "仅用于私有局域网服务，默认关闭",
                        checked = config.allowHttpForCustomHost,
                        onCheckedChange = { onConfigUpdate { prefs.setAllowHttpForCustomHost(it) } }
                    )
                    TextButton(onClick = {
                        onConfigUpdate {
                            prefs.setCustomSourceUrl(customUrl)
                            prefs.setCustomSourceJsonPath(customPath)
                        }
                    }) {
                        Text("保存自定义源")
                    }
                }

                OutlinedTextField(
                    value = extraHosts,
                    onValueChange = { extraHosts = it },
                    label = { Text("额外授权图片 CDN 域名（逗号分隔）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { onConfigUpdate { prefs.setExtraImageHosts(extraHosts) } }) {
                    Text("保存额外白名单域名")
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text("表情包磁盘缓存：$mediaCacheText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                val rows = withContext(Dispatchers.IO) {
                                    ShurufaHttpClient.auditDb(context).listRecent(120)
                                }
                                auditLogs = rows
                                showAuditDialog = true
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("网络审计日志", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    ShurufaHttpClient.clearMediaCache(context)
                                }
                                mediaCacheText = "0.00 MB / 50.00 MB"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("清除缓存", maxLines = 1)
                    }
                }
            }

            // 6. GitHub 私有仓同步（阶段 5）
            SectionCard(title = "GitHub 私有仓同步（hwebuse/shurufa_data）") {
                Text(
                    "仅同步 user_freq、custom_phrases、置顶剪贴板、非敏感设置与收藏表情元数据；严禁同步普通剪贴板历史、基础大词库和任何密钥。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = githubPat,
                    onValueChange = { githubPat = it },
                    label = { Text("Fine-grained PAT（仅授 shurufa_data 读写权限）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = syncPassphrase,
                    onValueChange = { syncPassphrase = it },
                    label = { Text("可选端到端加密口令（PBKDF2 + AES-256-GCM）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    secureStore.putSecret(SecurePrefsStore.SECRET_GITHUB_PAT, githubPat.trim())
                    secureStore.putSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE, syncPassphrase.trim())
                    syncStatus = "已加密保存至本地 Android Keystore"
                }) {
                    Text("安全保存同步凭据")
                }
                Text(syncStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !syncBusy,
                        onClick = {
                            syncBusy = true
                            syncStatus = "正在上传至 hwebuse/shurufa_data…"
                            scope.launch {
                                val res = syncManager.uploadAll()
                                syncStatus = res.message
                                syncBusy = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("立即上传", maxLines = 1) }
                    OutlinedButton(
                        enabled = !syncBusy,
                        onClick = {
                            syncBusy = true
                            syncStatus = "正在拉取并智能合并…"
                            scope.launch {
                                val res = syncManager.pullAndMerge()
                                syncStatus = res.message
                                syncBusy = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("拉取合并", maxLines = 1) }
                }
            }

            } // end tab 2 (联网)

            if (selectedTab == 3) {
            // 7. 应用内手动检查更新（阶段 5）
            SectionCard(title = "应用内检查更新（GitHub Releases）") {
                Text(updateStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (updateProgress in 0..100) {
                    Spacer(Modifier.height(4.dp))
                    Text("下载进度：$updateProgress%", style = MaterialTheme.typography.labelSmall)
                }
                latestRelease?.takeIf { it.hasUpdate }?.let { rel ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "发现新版本 ${rel.tagName}（${String.format(Locale.US, "%.2f MB", rel.apkSizeBytes / (1024.0 * 1024.0))}）\n${rel.notes.take(400)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !updateBusy,
                        onClick = {
                            updateBusy = true
                            updateStatus = "正在检查 GitHub Releases 最新版本…"
                            scope.launch {
                                when (val res = AppUpdater.checkLatest(context)) {
                                    is AppUpdater.CheckResult.Ok -> {
                                        latestRelease = res.info
                                        updateStatus = if (res.info.hasUpdate) {
                                            "发现新版本 ${res.info.tagName}，可点击右侧下载覆盖升级"
                                        } else {
                                            "已是最新版本（远端 ${res.info.tagName}）"
                                        }
                                    }
                                    is AppUpdater.CheckResult.Error -> {
                                        updateStatus = res.message
                                    }
                                }
                                updateBusy = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("检查更新", maxLines = 1) }
                    val canInstall = latestRelease?.hasUpdate == true
                    Button(
                        enabled = canInstall && !updateBusy,
                        onClick = {
                            val rel = latestRelease ?: return@Button
                            updateBusy = true
                            updateProgress = 0
                            updateStatus = "正在下载并校验 SHA-256…"
                            scope.launch {
                                val res = AppUpdater.downloadApk(context, rel) { pct -> updateProgress = pct }
                                res.onSuccess { file ->
                                    val launched = AppUpdater.launchInstaller(context, file)
                                    updateStatus = if (launched) {
                                        "已拉起系统安装器覆盖升级（保留全部本地数据）"
                                    } else {
                                        "请先开启「允许安装未知应用」后再次点击"
                                    }
                                }.onFailure { err ->
                                    updateStatus = err.message ?: "下载失败"
                                }
                                updateBusy = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("下载并安装", maxLines = 1) }
                }
            }

            // 8. 实机快速测试区
            SectionCard(title = "键盘实机测试区") {
                OutlinedTextField(
                    value = normalTestText,
                    onValueChange = { normalTestText = it },
                    label = { Text("普通文本框（测上滑、空格滑光标、退格左滑撤销）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = numberTestText,
                    onValueChange = { numberTestText = it },
                    label = { Text("数字输入框（验证自动弹专用数字键盘）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passwordTestText,
                    onValueChange = { passwordTestText = it },
                    label = { Text("密码框（验证隐私熔断与禁缓存撤销）") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            // 6. 隐私与透明声明
            SectionCard(title = "隐私与版本信息") {
                Text("包名：${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.bodySmall)
                Text("版本：v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Shurufa v${BuildConfig.VERSION_NAME} 完整版：打字/词库/简繁/剪贴板/编辑/Emoji 100% 离线；仅在主动触发「搜图 / 同步 GitHub / 检查更新」时联网，并强制经过 OkHttp 白名单与本地审计日志。零统计、零埋点、零广告、零 C++/NDK 黑盒引擎。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            } // end tab 3 (系统)
            Spacer(Modifier.height(16.dp))
            }
        }
    }

    editingKey?.let { key ->
        EditSwipeSymbolDialog(
            key = key,
            currentSymbol = config.swipeSymbolMap.rawSymbolFor(key).orEmpty(),
            onDismiss = { editingKey = null },
            onSave = { newSymbol ->
                onConfigUpdate { prefs.setSwipeSymbolOverride(key, newSymbol) }
                editingKey = null
            }
        )
    }

    if (showCustomPhrasesDialog) {
        AlertDialog(
            onDismissRequest = { showCustomPhrasesDialog = false },
            title = { Text("自定义短语（手动造词）") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "输入纯小写字母编码与对应内容；打字输入该编码时会置顶显示（如 yx → 邮箱，dz → 地址）。同编码覆盖更新。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newPhraseAbbr,
                        onValueChange = { v ->
                            newPhraseAbbr = v.lowercase().filter { it in 'a'..'z' }.take(16)
                            phraseError = ""
                        },
                        label = { Text("触发编码（仅小写字母 a-z）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPhraseContent,
                        onValueChange = { v ->
                            newPhraseContent = v
                            phraseError = ""
                        },
                        label = { Text("上屏内容（任意词句）") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (phraseError.isNotEmpty()) {
                        Text(phraseError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = {
                            val abbr = newPhraseAbbr.trim().lowercase()
                            val content = newPhraseContent.trim()
                            if (abbr.isEmpty() || content.isEmpty()) {
                                phraseError = "请同时填写编码和内容"
                                return@Button
                            }
                            scope.launch {
                                val updated = withContext(Dispatchers.IO) {
                                    val user = UserDictHelper(context)
                                    user.upsertCustomPhrase(abbr, content)
                                    val list = user.listActiveCustomPhrases()
                                    user.close()
                                    list
                                }
                                customPhrases = updated
                                newPhraseAbbr = ""
                                newPhraseContent = ""
                                phraseError = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("添加 / 更新短语")
                    }
                    HorizontalDivider()
                    if (customPhrases.isEmpty()) {
                        Text(
                            "暂无自定义短语",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        customPhrases.forEach { rec ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.abbr, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    Text(rec.content, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        val updated = withContext(Dispatchers.IO) {
                                            val user = UserDictHelper(context)
                                            user.deleteCustomPhrase(rec.abbr)
                                            val list = user.listActiveCustomPhrases()
                                            user.close()
                                            list
                                        }
                                        customPhrases = updated
                                    }
                                }) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomPhrasesDialog = false }) {
                    Text("完成")
                }
            }
        )
    }

    if (showClearUserDictDialog) {
        AlertDialog(
            onDismissRequest = { showClearUserDictDialog = false },
            title = { Text("确认清空用户词频？") },
            text = { Text("将重置所有本地动态词频、置顶词与自造词（不影响只读基础词库）。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearUserDictDialog = false
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val user = UserDictHelper(context)
                            user.clearAllUserFreq()
                            user.close()
                        }
                        userEntryCount = 0
                        nextWordCount = 0
                    }
                }) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearUserDictDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showAuditDialog) {
        val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showAuditDialog = false },
            title = { Text("网络审计日志（最近 ${auditLogs.size} 条）") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (auditLogs.isEmpty()) {
                        Text("暂无任何网络请求记录（完全离线）。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        auditLogs.forEach { entry ->
                            val statusTag = if (!entry.allowed) "已拦截" else "HTTP ${entry.httpStatus}"
                            Text(
                                "${fmt.format(Date(entry.ts))} · $statusTag · ${entry.host}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (entry.allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                "${entry.method} ${entry.urlRedacted}\n上行 ${entry.txBytes}B · 下行 ${entry.rxBytes}B · ${entry.durationMs}ms" +
                                    (entry.errorMsg?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAuditDialog = false }) { Text("关闭") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            ShurufaHttpClient.auditDb(context).clearAll()
                        }
                        auditLogs = emptyList()
                    }
                }) { Text("清空日志") }
            }
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(5.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun KeyboardSizePreview(
    heightScalePercent: Int,
    bottomPaddingExtraDp: Int,
    oneHandMode: OneHandMode
) {
    // 以 0.36 比例微缩呈现真实键盘高度与手势安全区比例
    val keyAreaHeightDp = (226f * (heightScalePercent / 100f) * 0.36f).dp
    val toolbarHeightDp = (40f * 0.36f).dp
    val bottomGapDp = (bottomPaddingExtraDp * 0.6f).dp
    val widthFraction = if (oneHandMode == OneHandMode.OFF) 1f else 0.82f
    val alignment = when (oneHandMode) {
        OneHandMode.LEFT -> Alignment.CenterStart
        OneHandMode.RIGHT -> Alignment.CenterEnd
        OneHandMode.OFF -> Alignment.Center
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Toolbar preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(toolbarHeightDp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "工具条 40dp",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(3.dp))
            // Key area preview respecting one-hand mode
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(widthFraction)
                        .height(keyAreaHeightDp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "26 键主体 ${(226 * heightScalePercent / 100)}dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            // Bottom safe area extra inset preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bottomGapDp.coerceAtLeast(2.dp))
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                if (bottomPaddingExtraDp >= 12) {
                    Text(
                        "额外抬高 ${bottomPaddingExtraDp}dp",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            // Simulated MIUI gesture pill
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                )
            }
        }
    }
}

@Composable
private fun SymbolMappingRow(
    label: String,
    keys: List<Char>,
    symbolMap: SwipeSymbolMap,
    onKeyClick: (Char) -> Unit
) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            keys.forEach { key ->
                val sym = symbolMap.rawSymbolFor(key).orEmpty()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onKeyClick(key) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        sym.ifEmpty { "空" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        key.uppercaseChar().toString(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun EditSwipeSymbolDialog(
    key: Char,
    currentSymbol: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember(key) { mutableStateOf(currentSymbol) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义 ${key.uppercaseChar()} 键上滑符号") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(2) },
                label = { Text("最多 2 个字符（留空则清除）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
