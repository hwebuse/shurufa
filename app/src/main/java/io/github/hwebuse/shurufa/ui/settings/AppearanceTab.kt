package io.github.hwebuse.shurufa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.config.KeyboardThemePreset
import io.github.hwebuse.shurufa.config.OneHandMode
import io.github.hwebuse.shurufa.ime.HapticHelper
import io.github.hwebuse.shurufa.ime.SwipeSymbolMap
import kotlin.math.roundToInt

@Composable
internal fun AppearanceTabContent(
    config: ImeConfig,
    prefs: ImePreferences,
    hapticHelper: HapticHelper,
    onConfigUpdate: (() -> Unit) -> Unit,
    onEditSwipeKey: (Char) -> Unit
) {
    // 素雅键盘配色预设
    SectionCard(title = "键盘配色预设（素雅耐看）") {
        Text(
            "默认/素纸/雾灰/莫奈均自动跟随系统深浅色；纯黑为 AMOLED 夜间省电模式。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            KeyboardThemePreset.entries.forEachIndexed { idx, preset ->
                SegmentedButton(
                    selected = config.keyboardThemePreset == preset,
                    onClick = { onConfigUpdate { prefs.setKeyboardThemePreset(preset) } },
                    shape = SegmentedButtonDefaults.itemShape(idx, KeyboardThemePreset.entries.size)
                ) {
                    Text(preset.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }

    SectionCard(title = "键盘高度与全面屏底部安全区（实时预览）") {
        KeyboardSizePreview(
            heightScalePercent = config.heightScalePercent,
            bottomPaddingExtraDp = config.bottomPaddingExtraDp,
            oneHandMode = config.oneHandMode
        )
        Spacer(Modifier.height(10.dp))

        Text("键盘总高度缩放：${config.heightScalePercent}%", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = config.heightScalePercent.toFloat(),
            onValueChange = { v -> onConfigUpdate { prefs.setHeightScalePercent(v.roundToInt()) } },
            valueRange = 80f..130f,
            steps = 49
        )

        Text("底部安全区额外抬高：${config.bottomPaddingExtraDp} dp", style = MaterialTheme.typography.bodyMedium)
        Text(
            "在 MIUI 14 全面屏手势条上方额外留白（0dp ~ 48dp），防止误触底部返回桌面。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = config.bottomPaddingExtraDp.toFloat(),
            onValueChange = { v -> onConfigUpdate { prefs.setBottomPaddingExtraDp(v.roundToInt()) } },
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
                    shape = SegmentedButtonDefaults.itemShape(idx, OneHandMode.entries.size)
                ) {
                    Text(mode.label)
                }
            }
        }
    }

    SectionCard(title = "触感反馈与手势微调") {
        SwitchRow(
            title = "按键线性马达震动",
            subtitle = "区分字母键与功能键震感（Redmi Note 9 Pro 友好）",
            checked = config.hapticEnabled,
            onCheckedChange = { checked ->
                onConfigUpdate { prefs.setHapticEnabled(checked) }
                if (checked) hapticHelper.performKeyTap(true, config.hapticDurationMs, false, config.systemHapticMode)
            }
        )
        if (config.hapticEnabled) {
            val hapticModes = listOf(false to "自定义时长", true to "系统清脆")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                hapticModes.forEachIndexed { idx, (isSystem, label) ->
                    SegmentedButton(
                        selected = config.systemHapticMode == isSystem,
                        onClick = { onConfigUpdate { prefs.setSystemHapticMode(isSystem) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, hapticModes.size)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            if (!config.systemHapticMode) {
                Spacer(Modifier.height(4.dp))
                Text("震动强度：${config.hapticDurationMs} ms", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = config.hapticDurationMs.toFloat(),
                    onValueChange = { v -> onConfigUpdate { prefs.setHapticDurationMs(v.roundToInt()) } },
                    onValueChangeFinished = { hapticHelper.performKeyTap(true, config.hapticDurationMs, false) },
                    valueRange = 5f..30f,
                    steps = 24
                )
            } else {
                Text(
                    "调用系统 KEYBOARD_TAP / KEYBOARD_PRESS 触感常量，延迟更低、手感更清脆。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

        Text("上滑触发灵敏度：${config.swipeUpThresholdDp} dp", style = MaterialTheme.typography.bodyMedium)
        Text(
            "数值越小越灵敏；越大越不易误触。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = config.swipeUpThresholdDp.toFloat(),
            onValueChange = { v -> onConfigUpdate { prefs.setSwipeUpThresholdDp(v.roundToInt()) } },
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
        SwitchRow(
            title = "成对中文标点自动补全",
            subtitle = "输入 （ 《 “ ‘ 【 时自动补全右半并把光标置中，空对退格同步删除",
            checked = config.autoPairChinesePunct,
            onCheckedChange = { onConfigUpdate { prefs.setAutoPairChinesePunct(it) } }
        )
    }

    SectionCard(title = "上滑符号映射（点击任意键帽自定义）") {
        Text(
            "已对齐百度手机输入法 26 键布局（第二排 ～ @ # $ % & * ( )，第三排 ' 、 - _ ： ； `；空格左为「，/！」、右为「。/？」合一键）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        SymbolMappingRow(
            label = "第二排 A–L",
            keys = SwipeSymbolMap.ROW_2_KEYS,
            symbolMap = config.swipeSymbolMap,
            onKeyClick = onEditSwipeKey
        )
        Spacer(Modifier.height(8.dp))
        SymbolMappingRow(
            label = "第三排 Z–M",
            keys = SwipeSymbolMap.ROW_3_KEYS,
            symbolMap = config.swipeSymbolMap,
            onKeyClick = onEditSwipeKey
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = { onConfigUpdate { prefs.resetSwipeSymbols() } }) {
                Text("恢复默认映射")
            }
        }
    }
}
