package io.github.hwebuse.shurufa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.engine.InputMode

@Composable
internal fun InputTabContent(
    config: ImeConfig,
    imeEnabled: Boolean,
    imeDefault: Boolean,
    dictSummary: String,
    userEntryCount: Int,
    nextWordCount: Int,
    customPhraseCount: Int,
    prefs: ImePreferences,
    onConfigUpdate: (() -> Unit) -> Unit,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onOpenPowerSettings: () -> Unit,
    onOpenCustomPhrases: () -> Unit,
    onOpenClearDialog: () -> Unit
) {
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
        Spacer(Modifier.height(6.dp))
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
            title = "候选栏联想 Emoji 与国旗",
            subtitle = "打「日本 / 苹果 / 心」等词时在词后展示 🇯🇵 🍎 ❤️（纯离线）",
            checked = config.emojiSuggestEnabled,
            onCheckedChange = { onConfigUpdate { prefs.setEmojiSuggestEnabled(it) } }
        )
        SwitchRow(
            title = "上屏后显示下一词联想（离线学习排序）",
            subtitle = "打完字后推荐后续词，长按联想词可单条重置（密码框禁用）",
            checked = config.nextWordPredictionEnabled,
            onCheckedChange = { onConfigUpdate { prefs.setNextWordPredictionEnabled(it) } }
        )
        SwitchRow(
            title = "纯五笔 z 键引导临时拼音反查",
            subtitle = "开启后纯五笔敲 z + 拼音可直接反查汉字与五笔码（2~4 位仍通配）",
            checked = config.pureWubiZReversePinyin,
            onCheckedChange = { onConfigUpdate { prefs.setPureWubiZReversePinyin(it) } }
        )
        SwitchRow(
            title = "拼音模糊音：平翘舌（z/c/s ↔ zh/ch/sh）",
            subtitle = "默认关闭；开启后模糊匹配权重略低于精确拼音",
            checked = config.fuzzyInitials,
            onCheckedChange = { onConfigUpdate { prefs.setFuzzyInitials(it) } }
        )
        SwitchRow(
            title = "拼音模糊音：前后鼻音（an/en/in ↔ ang/eng/ing）",
            subtitle = "默认关闭；最多展开 8 个等价音节变体以保证响应速度",
            checked = config.fuzzyFinals,
            onCheckedChange = { onConfigUpdate { prefs.setFuzzyFinals(it) } }
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        Text(dictSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "用户调频 / 自造词：$userEntryCount 条 · 联想学习：$nextWordCount 条 · 自定义短语：$customPhraseCount 条",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
                onClick = onOpenCustomPhrases,
                modifier = Modifier.weight(1f).height(34.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text("自定义短语/造词", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenClearDialog,
                modifier = Modifier.weight(1f).height(34.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text("清空词频与联想", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
