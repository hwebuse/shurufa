package io.github.hwebuse.shurufa.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.BuildConfig
import io.github.hwebuse.shurufa.update.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun SystemTabContent(
    context: Context,
    scope: CoroutineScope
) {
    var updateStatus by remember { mutableStateOf("当前版本 v${BuildConfig.VERSION_NAME}（仅手动检查）") }
    var latestRelease by remember { mutableStateOf<AppUpdater.ReleaseInfo?>(null) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var updateBusy by remember { mutableStateOf(false) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    var normalTestText by remember { mutableStateOf("") }
    var passwordTestText by remember { mutableStateOf("") }
    var numberTestText by remember { mutableStateOf("") }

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

            if (downloadJob?.isActive == true) {
                OutlinedButton(
                    onClick = {
                        downloadJob?.cancel()
                        downloadJob = null
                        updateBusy = false
                        updateProgress = -1
                        updateStatus = "已取消下载"
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("取消下载", maxLines = 1) }
            } else {
                val canInstall = latestRelease?.hasUpdate == true
                Button(
                    enabled = canInstall && !updateBusy,
                    onClick = {
                        val rel = latestRelease ?: return@Button
                        updateBusy = true
                        updateProgress = 0
                        updateStatus = "正在下载并校验 SHA-256…"
                        downloadJob = scope.launch {
                            try {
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
                            } catch (_: CancellationException) {
                                updateStatus = "已取消下载"
                            } finally {
                                downloadJob = null
                                updateBusy = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("下载并安装", maxLines = 1) }
            }
        }
    }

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

    SectionCard(title = "隐私与版本信息") {
        Text("包名：${BuildConfig.APPLICATION_ID}", style = MaterialTheme.typography.bodySmall)
        Text("版本：v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "素键手机输入法 v${BuildConfig.VERSION_NAME}：86 五笔 + 全拼混输，打字/词库/简繁/剪贴板/编辑/Emoji/联想 100% 离线；仅在主动触发「搜图 / 同步 GitHub / 检查更新」时联网，并强制经过 OkHttp 白名单与本地审计日志。零统计、零埋点、零广告、零 C++/NDK 黑盒引擎。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
