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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.BuildConfig
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.data.BaseDictHelper
import io.github.hwebuse.shurufa.data.NetworkAuditEntry
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.ime.HapticHelper
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import io.github.hwebuse.shurufa.sync.GitHubSyncManager
import io.github.hwebuse.shurufa.ui.settings.AppearanceTabContent
import io.github.hwebuse.shurufa.ui.settings.ClearUserDictDialog
import io.github.hwebuse.shurufa.ui.settings.CustomPhrasesDialog
import io.github.hwebuse.shurufa.ui.settings.EditSwipeSymbolDialog
import io.github.hwebuse.shurufa.ui.settings.InputTabContent
import io.github.hwebuse.shurufa.ui.settings.NetworkAuditDialog
import io.github.hwebuse.shurufa.ui.settings.NetworkTabContent
import io.github.hwebuse.shurufa.ui.settings.SystemTabContent
import io.github.hwebuse.shurufa.ui.theme.ShurufaTheme
import io.github.hwebuse.shurufa.update.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Jetpack Compose (Material 3) 设置与测试页，按 4 个标签页拆分至 ui/settings/。
 * 切回页面自动刷新统计与缓存并清理过期更新包；若用户开启自动检查更新，仅在打开本页时按间隔触发。
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var prefs: ImePreferences
    private lateinit var hapticHelper: HapticHelper
    private var imeEnabledState = mutableStateOf(false)
    private var imeDefaultState = mutableStateOf(false)
    private var refreshTickState = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = ImePreferences(this)
        hapticHelper = HapticHelper(this)
        refreshImeStatus()
        // 启动时静默清理已完成安装或过期的更新残留 APK
        AppUpdater.cleanupStaleApk(this)

        setContent {
            ShurufaTheme {
                var config by remember { mutableStateOf(prefs.load()) }
                val imeEnabled by imeEnabledState
                val imeDefault by imeDefaultState
                val refreshTick by refreshTickState
                SettingsScreen(
                    config = config,
                    imeEnabled = imeEnabled,
                    imeDefault = imeDefault,
                    refreshTick = refreshTick,
                    onConfigUpdate = { updater ->
                        updater()
                        config = prefs.load()
                    },
                    onForceReloadConfig = { config = prefs.load() },
                    onBumpRefresh = { refreshTickState.intValue++ },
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
        refreshTickState.intValue++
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
        runCatching { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
    }

    private fun showImePicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    private fun openMiuiPowerOrDetails() {
        val openedMiui = runCatching {
            val intent = Intent("miui.intent.action.POWER_HIDE_MODE_APP_LIST").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        }.getOrDefault(false)
        if (!openedMiui) {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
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
    refreshTick: Int,
    onConfigUpdate: (() -> Unit) -> Unit,
    onForceReloadConfig: () -> Unit,
    onBumpRefresh: () -> Unit,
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
    var showCustomPhrasesDialog by remember { mutableStateOf(false) }
    var auditLogs by remember { mutableStateOf<List<NetworkAuditEntry>>(emptyList()) }
    var autoUpdateInfo by remember { mutableStateOf<AppUpdater.ReleaseInfo?>(null) }
    var mediaCacheText by remember { mutableStateOf("计算中…") }
    var dictSummary by remember { mutableStateOf("正在读取本地词库信息…") }
    var userEntryCount by remember { mutableIntStateOf(0) }
    var nextWordCount by remember { mutableIntStateOf(0) }
    var customPhrases by remember { mutableStateOf<List<UserDictHelper.CustomPhraseRecord>>(emptyList()) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secureStore = remember { SecurePrefsStore(context) }
    val syncManager = remember { GitHubSyncManager(context, prefs, secureStore) }

    // 前台按需检查更新（默认关闭；绝不在输入法打字或后台静默联网）
    LaunchedEffect(Unit) {
        val found = AppUpdater.checkIfDue(context, prefs)
        if (found != null) {
            autoUpdateInfo = found
            onForceReloadConfig()
        }
    }

    LaunchedEffect(refreshTick) {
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
            val cacheMb = String.format(Locale.US, "%.2f MB", cacheBytes / (1024.0 * 1024.0))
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
                        Text("素键手机输入法设置", fontWeight = FontWeight.SemiBold)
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
                        text = {
                            if (idx == 3 && autoUpdateInfo != null) {
                                BadgedBox(badge = { Badge() }) {
                                    Text(
                                        title,
                                        modifier = Modifier.padding(end = 6.dp),
                                        fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            } else {
                                Text(
                                    title,
                                    fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    )
                }
            }
            if (selectedTab != 3) {
                autoUpdateInfo?.let { rel ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "发现新版本 ${rel.tagName}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                TextButton(
                                    onClick = {
                                        onConfigUpdate { prefs.setSkippedUpdateTag(rel.tagName) }
                                        autoUpdateInfo = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("跳过", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = { selectedTab = 3 },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("查看更新", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(currentScroll)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    0 -> InputTabContent(
                        config = config,
                        imeEnabled = imeEnabled,
                        imeDefault = imeDefault,
                        dictSummary = dictSummary,
                        userEntryCount = userEntryCount,
                        nextWordCount = nextWordCount,
                        customPhraseCount = customPhrases.size,
                        prefs = prefs,
                        onConfigUpdate = onConfigUpdate,
                        onOpenImeSettings = onOpenImeSettings,
                        onShowImePicker = onShowImePicker,
                        onOpenPowerSettings = onOpenPowerSettings,
                        onOpenCustomPhrases = { showCustomPhrasesDialog = true },
                        onOpenClearDialog = { showClearUserDictDialog = true }
                    )
                    1 -> AppearanceTabContent(
                        config = config,
                        prefs = prefs,
                        hapticHelper = hapticHelper,
                        onConfigUpdate = onConfigUpdate,
                        onEditSwipeKey = { editingKey = it }
                    )
                    2 -> NetworkTabContent(
                        context = context,
                        scope = scope,
                        config = config,
                        prefs = prefs,
                        secureStore = secureStore,
                        syncManager = syncManager,
                        mediaCacheText = mediaCacheText,
                        onMediaCacheCleared = { mediaCacheText = "0.00 MB" },
                        onConfigUpdate = onConfigUpdate,
                        onOpenAuditLogs = { rows ->
                            auditLogs = rows
                            showAuditDialog = true
                        },
                        onSyncCompleted = {
                            onForceReloadConfig()
                            onBumpRefresh()
                        }
                    )
                    else -> SystemTabContent(
                        context = context,
                        scope = scope,
                        config = config,
                        prefs = prefs,
                        autoUpdateInfo = autoUpdateInfo,
                        onConfigUpdate = onConfigUpdate,
                        onDismissAutoUpdate = { autoUpdateInfo = null }
                    )
                }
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
        CustomPhrasesDialog(
            context = context,
            scope = scope,
            customPhrases = customPhrases,
            onPhrasesChanged = { customPhrases = it },
            onDismiss = { showCustomPhrasesDialog = false }
        )
    }

    if (showClearUserDictDialog) {
        ClearUserDictDialog(
            onConfirm = {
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
            },
            onDismiss = { showClearUserDictDialog = false }
        )
    }

    if (showAuditDialog) {
        NetworkAuditDialog(
            context = context,
            scope = scope,
            auditLogs = auditLogs,
            onCleared = { auditLogs = emptyList() },
            onDismiss = { showAuditDialog = false }
        )
    }
}
