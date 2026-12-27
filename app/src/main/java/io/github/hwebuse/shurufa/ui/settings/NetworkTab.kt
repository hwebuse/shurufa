package io.github.hwebuse.shurufa.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.hwebuse.shurufa.config.ImeConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.data.NetworkAuditEntry
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import io.github.hwebuse.shurufa.sync.GitHubSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NetworkTabContent(
    context: Context,
    scope: CoroutineScope,
    config: ImeConfig,
    prefs: ImePreferences,
    secureStore: SecurePrefsStore,
    syncManager: GitHubSyncManager,
    mediaCacheText: String,
    onMediaCacheCleared: () -> Unit,
    onConfigUpdate: (() -> Unit) -> Unit,
    onOpenAuditLogs: (List<NetworkAuditEntry>) -> Unit,
    onSyncCompleted: () -> Unit
) {
    var apihzId by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_ID).orEmpty()) }
    var apihzKey by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_KEY).orEmpty()) }
    var bqbProxy by remember { mutableStateOf(config.chineseBqbProxyPrefix) }
    var customUrl by remember { mutableStateOf(config.customSourceUrl) }
    var customPath by remember { mutableStateOf(config.customSourceJsonPath) }
    var extraHosts by remember { mutableStateOf(config.extraImageHosts) }
    var syncRepo by remember { mutableStateOf(config.githubSyncRepo) }
    var githubPat by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_GITHUB_PAT).orEmpty()) }
    var syncPassphrase by remember { mutableStateOf(secureStore.getSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE).orEmpty()) }
    var syncStatus by remember { mutableStateOf("默认全部数据仅存本地；不配置同步不影响正常打字使用") }
    var syncBusy by remember { mutableStateOf(false) }

    SectionCard(title = "表情包搜图与网络透明审计") {
        Text(
            "打字全程 100% 离线，仅在主动打开「搜图」面板发起搜索时联网；所有请求受 OkHttp 域名白名单（含重定向校验）与本地审计日志强制管控。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))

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

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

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

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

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

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            "表情包磁盘缓存：$mediaCacheText（含 stickers/ 30MB LRU 限额）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
                        onOpenAuditLogs(rows)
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
                        onMediaCacheCleared()
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("清除缓存", maxLines = 1)
            }
        }
    }

    SectionCard(title = "GitHub 私有仓同步（可选）") {
        Text(
            "所有词频、自造词、联想与设置默认只保存在手机本地；不配置仅不能跨设备同步，不影响正常使用。其他人如需同步，将下方仓库改成你自己的 Private 仓库并填入对应 PAT 即可。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "同步 6 份文件：user_freq、custom_phrases、next_word_freq、置顶剪贴板、非敏感设置与收藏表情元数据；绝不同步普通剪贴板历史、基础大词库和任何密钥。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = syncRepo,
            onValueChange = { syncRepo = it },
            label = { Text("私有同步仓库（用户名/仓库名，支持粘贴 URL）") },
            placeholder = { Text("例如：alice/shurufa_data") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = githubPat,
            onValueChange = { githubPat = it },
            label = { Text("Fine-grained PAT（仅授该私有仓读写权限）") },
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
            val normalized = GitHubSyncManager.normalizeRepo(syncRepo)
            if (normalized == null) {
                syncStatus = "仓库格式不正确，请填写「用户名/仓库名」"
                return@TextButton
            }
            syncRepo = normalized
            onConfigUpdate { prefs.setGithubSyncRepo(normalized) }
            secureStore.putSecret(SecurePrefsStore.SECRET_GITHUB_PAT, githubPat.trim())
            secureStore.putSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE, syncPassphrase.trim())
            syncStatus = "已保存：$normalized（凭据加密存本地 Keystore）"
        }) {
            Text("安全保存同步配置")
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
                    val normalized = GitHubSyncManager.normalizeRepo(syncRepo)
                    if (normalized == null) {
                        syncStatus = "仓库格式不正确，请填写「用户名/仓库名」"
                        return@Button
                    }
                    syncRepo = normalized
                    onConfigUpdate { prefs.setGithubSyncRepo(normalized) }
                    syncBusy = true
                    syncStatus = "正在上传至 $normalized…"
                    scope.launch {
                        val res = syncManager.uploadAll(normalized)
                        syncStatus = res.message
                        syncBusy = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("立即上传", maxLines = 1) }
            OutlinedButton(
                enabled = !syncBusy,
                onClick = {
                    val normalized = GitHubSyncManager.normalizeRepo(syncRepo)
                    if (normalized == null) {
                        syncStatus = "仓库格式不正确，请填写「用户名/仓库名」"
                        return@OutlinedButton
                    }
                    syncRepo = normalized
                    onConfigUpdate { prefs.setGithubSyncRepo(normalized) }
                    syncBusy = true
                    syncStatus = "正在拉取并智能合并…"
                    scope.launch {
                        val res = syncManager.pullAndMerge(normalized)
                        syncStatus = res.message
                        syncBusy = false
                        onSyncCompleted()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("拉取合并", maxLines = 1) }
        }
    }
}
