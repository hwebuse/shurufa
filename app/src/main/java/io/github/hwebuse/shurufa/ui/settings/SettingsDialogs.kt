package io.github.hwebuse.shurufa.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.data.NetworkAuditEntry
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun EditSwipeSymbolDialog(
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
            TextButton(onClick = { onSave(text) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun CustomPhrasesDialog(
    context: Context,
    scope: CoroutineScope,
    customPhrases: List<UserDictHelper.CustomPhraseRecord>,
    onPhrasesChanged: (List<UserDictHelper.CustomPhraseRecord>) -> Unit,
    onDismiss: () -> Unit
) {
    var newPhraseAbbr by remember { mutableStateOf("") }
    var newPhraseContent by remember { mutableStateOf("") }
    var phraseError by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                            onPhrasesChanged(updated)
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
                                    onPhrasesChanged(updated)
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
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
internal fun ClearUserDictDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认清空用户词频？") },
        text = { Text("将重置所有本地动态词频、置顶词、自造词与二元联想学习（不影响只读基础词库）。") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("确认清空") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun NetworkAuditDialog(
    context: Context,
    scope: CoroutineScope,
    auditLogs: List<NetworkAuditEntry>,
    onCleared: () -> Unit,
    onDismiss: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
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
                        val rxText = if (entry.rxBytes >= 0L) "${entry.rxBytes}B" else "分块/压缩"
                        Text(
                            "${entry.method} ${entry.urlRedacted}\n上行 ${entry.txBytes}B · 下行 $rxText · ${entry.durationMs}ms" +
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
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            TextButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        ShurufaHttpClient.auditDb(context).clearAll()
                    }
                    onCleared()
                }
            }) { Text("清空日志") }
        }
    )
}
