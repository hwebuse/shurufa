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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.ime.HapticHelper
import io.github.hwebuse.shurufa.ime.SwipeSymbolMap
import io.github.hwebuse.shurufa.ui.theme.ShurufaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Jetpack Compose (Material 3) 设置与测试页。
 * 遵循隐私铁律：零第三方统计/联网依赖，跟随系统深浅色模式。
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var prefs: ImePreferences
    private lateinit var hapticHelper: HapticHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = ImePreferences(this)
        hapticHelper = HapticHelper(this)

        setContent {
            ShurufaTheme {
                var config by remember { mutableStateOf(prefs.load()) }
                SettingsScreen(
                    config = config,
                    onConfigUpdate = { updater ->
                        updater()
                        config = prefs.load()
                    },
                    prefs = prefs,
                    hapticHelper = hapticHelper,
                    onOpenImeSettings = { openImeSettings() },
                    onShowImePicker = { showImePicker() },
                    onOpenAppDetails = { openAppDetails() }
                )
            }
        }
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

    private fun openAppDetails() {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    config: ImeConfig,
    onConfigUpdate: (() -> Unit) -> Unit,
    prefs: ImePreferences,
    hapticHelper: HapticHelper,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onOpenAppDetails: () -> Unit
) {
    var editingKey by remember { mutableStateOf<Char?>(null) }
    var showClearUserDictDialog by remember { mutableStateOf(false) }
    var dictSummary by remember { mutableStateOf("正在读取本地词库信息…") }
    var userEntryCount by remember { mutableIntStateOf(0) }
    var normalTestText by remember { mutableStateOf("") }
    var passwordTestText by remember { mutableStateOf("") }
    var numberTestText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val base = BaseDictHelper(context)
            val user = UserDictHelper(context)
            val meta = base.readMetaSummary()
            val count = user.countActiveEntries()
            base.close()
            user.close()
            val wubi = meta["wubi_count"] ?: "-"
            val py = meta["pinyin_count"] ?: "-"
            val rev = meta["reverse_count"] ?: "-"
            Triple("五笔86: $wubi 条 · 全拼: $py 条 · 反查: $rev 条", count, Unit)
        }.let { (summary, count, _) ->
            dictSummary = summary
            userEntryCount = count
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. 启用与 MIUI 14 省电快捷入口
            SectionCard(title = "启用与 MIUI 14 省电设置") {
                Text(
                    "依次启用并切换为默认输入法；红米 / MIUI 14 建议将省电策略设为「无限制」以防后台被杀。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenImeSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("1. 启用输入法", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onShowImePicker,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("2. 切换默认", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenAppDetails,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("3. 应用详情（设省电策略为「无限制」）")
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
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(dictSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("用户调频 / 自造词：$userEntryCount 条（底层统一按简体累计）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { showClearUserDictDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("清空本地用户词频与自造词")
                }
            }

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
                    "已对齐百度手机输入法 26 键布局（第二排 ! @ # $ % & * ( )，第三排 ' 、 - _ ： ； ？；逗号/句号位于底部右手合一键）。",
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

            // 5. 实机快速测试区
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
                    "当前阶段 3 构建未声明 INTERNET 权限，剪贴板/编辑/Emoji/词库/简繁均 100% 离线，零第三方统计、零埋点、零广告、零 C++/NDK 黑盒引擎。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(16.dp))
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
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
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
            .padding(vertical = 4.dp),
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
