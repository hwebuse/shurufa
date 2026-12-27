package io.github.hwebuse.shurufa.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.hwebuse.shurufa.BuildConfig
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException

/**
 * 纯 Kotlin 更新检查策略（零 Android 依赖，便于单元测试）。
 */
object UpdateCheckPolicy {
    const val DAY_MS = 24L * 60L * 60L * 1000L
    const val FAILURE_BACKOFF_MS = 6L * 60L * 60L * 1000L

    fun shouldCheckNow(
        intervalDays: Int,
        lastCheckTs: Long,
        lastFailedTs: Long,
        nowMs: Long
    ): Boolean {
        if (intervalDays <= 0) return false
        if (lastFailedTs > 0L && nowMs - lastFailedTs in 0 until FAILURE_BACKOFF_MS) {
            return false
        }
        val intervalMs = intervalDays * DAY_MS
        return lastCheckTs <= 0L || nowMs - lastCheckTs >= intervalMs
    }

    fun shouldNotify(remoteTag: String, localVersion: String, skippedTag: String): Boolean {
        if (remoteTag.isBlank()) return false
        if (skippedTag.isNotBlank() && skippedTag == remoteTag) return false
        return AppUpdater.isNewerVersion(remoteTag, localVersion)
    }

    fun friendlyNetworkError(e: Throwable, prefix: String): String = when (e) {
        is SocketTimeoutException -> "$prefix：连接超时，请检查网络或代理后重试"
        is UnknownHostException -> "$prefix：无法解析服务器地址，请检查网络连接"
        is ConnectException -> "$prefix：无法连接到 GitHub，请检查网络或代理"
        is SSLException -> "$prefix：TLS 安全连接失败，请检查网络环境与系统时间"
        else -> "$prefix：${e.message ?: "网络异常"}"
    }
}

/**
 * GitHub Releases 应用内检查更新与覆盖安装。
 * 仅在手动点击或用户开启「打开设置时自动检查」后于前台触发，绝不在打字或后台静默联网。
 * 严格校验 SHA-256 摘要（若 Release API 返回 digest），并复用 ShurufaHttpClient 白名单与审计日志。
 */
object AppUpdater {

    data class ReleaseInfo(
        val tagName: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val expectedSha256: String?,
        val hasUpdate: Boolean
    )

    sealed class CheckResult {
        data class Ok(val info: ReleaseInfo, val etag: String?) : CheckResult()
        data class NotModified(val info: ReleaseInfo) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/hwebuse/shurufa/releases/latest"

    /**
     * 仅在设置页打开时按需调用：若未开启、未到期或处于失败退避期，则直接返回 null（零联网）。
     */
    suspend fun checkIfDue(context: Context, prefs: ImePreferences): ReleaseInfo? {
        val cfg = prefs.load()
        val now = System.currentTimeMillis()
        if (!UpdateCheckPolicy.shouldCheckNow(
                intervalDays = cfg.updateCheckIntervalDays,
                lastCheckTs = cfg.lastUpdateCheckTs,
                lastFailedTs = cfg.lastUpdateCheckFailedTs,
                nowMs = now
            )
        ) {
            return null
        }
        val cached = prefs.loadCachedReleaseRaw()?.toReleaseInfo()
        val etag = cfg.updateCheckEtag.takeIf { it.isNotEmpty() && cached != null }
        return when (val res = checkLatest(context, cachedEtag = etag, cachedInfo = cached)) {
            is CheckResult.Ok -> {
                prefs.setLastUpdateCheckTs(now)
                prefs.setLastUpdateCheckFailedTs(0L)
                res.etag?.let { prefs.setUpdateCheckEtag(it) }
                prefs.saveCachedRelease(
                    res.info.tagName,
                    res.info.notes,
                    res.info.apkName,
                    res.info.apkUrl,
                    res.info.apkSizeBytes,
                    res.info.expectedSha256
                )
                if (UpdateCheckPolicy.shouldNotify(res.info.tagName, BuildConfig.VERSION_NAME, cfg.skippedUpdateTag)) {
                    res.info
                } else {
                    null
                }
            }
            is CheckResult.NotModified -> {
                prefs.setLastUpdateCheckTs(now)
                prefs.setLastUpdateCheckFailedTs(0L)
                if (UpdateCheckPolicy.shouldNotify(res.info.tagName, BuildConfig.VERSION_NAME, cfg.skippedUpdateTag)) {
                    res.info
                } else {
                    null
                }
            }
            is CheckResult.Error -> {
                prefs.setLastUpdateCheckFailedTs(now)
                null
            }
        }
    }

    suspend fun checkLatest(
        context: Context,
        cachedEtag: String? = null,
        cachedInfo: ReleaseInfo? = null
    ): CheckResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .get()
        if (!cachedEtag.isNullOrEmpty() && cachedInfo != null) {
            builder.header("If-None-Match", cachedEtag)
        }
        try {
            ShurufaHttpClient.client(context.applicationContext).newCall(builder.build()).execute().use { resp ->
                if (resp.code == 304 && cachedInfo != null) {
                    val refreshed = cachedInfo.copy(
                        hasUpdate = isNewerVersion(cachedInfo.tagName, BuildConfig.VERSION_NAME)
                    )
                    return@withContext CheckResult.NotModified(refreshed)
                }
                if (resp.code == 403) {
                    return@withContext CheckResult.Error("检查更新受限（HTTP 403）：GitHub 匿名请求已达上限，请稍后再试")
                }
                if (!resp.isSuccessful) {
                    return@withContext CheckResult.Error("检查更新失败（HTTP ${resp.code}）")
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val tag = root.optString("tag_name", "")
                val notes = root.optString("body", "无更新说明")
                val assets = root.optJSONArray("assets")
                var apkName = ""
                var apkUrl = ""
                var apkSize = 0L
                var sha256: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = a.optString("browser_download_url", "")
                            apkSize = a.optLong("size", 0L)
                            val rawDigest = a.optString("digest", "")
                            if (rawDigest.startsWith("sha256:")) {
                                sha256 = rawDigest.removePrefix("sha256:").lowercase()
                            }
                            break
                        }
                    }
                }
                if (apkUrl.isEmpty() || !apkUrl.startsWith("https://", ignoreCase = true)) {
                    return@withContext CheckResult.Error("最新版本 $tag 未附带合法的 HTTPS APK 附件")
                }
                val newer = isNewerVersion(tag, BuildConfig.VERSION_NAME)
                val newEtag = resp.header("ETag")
                CheckResult.Ok(ReleaseInfo(tag, notes, apkName, apkUrl, apkSize, sha256, newer), newEtag)
            }
        } catch (e: Exception) {
            CheckResult.Error(UpdateCheckPolicy.friendlyNetworkError(e, "检查更新失败"))
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseInfo,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "shurufa-update.apk")
        val tmp = File(dir, "shurufa-update.apk.tmp")

        val req = Request.Builder().url(info.apkUrl).get().build()
        runCatching {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("下载 APK 失败（HTTP ${resp.code}）")
                }
                val body = resp.body ?: throw IllegalStateException("响应体为空")
                val total = if (body.contentLength() > 0) body.contentLength() else info.apkSizeBytes
                val md = MessageDigest.getInstance("SHA-256")
                var readSum = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            md.update(buf, 0, n)
                            readSum += n
                            if (total > 0) {
                                val pct = ((readSum * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                        output.fd.sync()
                    }
                }

                val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                if (!info.expectedSha256.isNullOrEmpty() && !actualSha.equals(info.expectedSha256, ignoreCase = true)) {
                    tmp.delete()
                    throw IllegalStateException("APK SHA-256 校验失败，已中止安装")
                }

                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                target
            }
        }
    }

    /** 清理已安装完成或过期的更新残留 APK，释放缓存空间。 */
    @Suppress("DEPRECATION")
    fun cleanupStaleApk(context: Context) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists()) return
        val tmp = File(dir, "shurufa-update.apk.tmp")
        if (tmp.exists() && System.currentTimeMillis() - tmp.lastModified() > 60L * 60L * 1000L) {
            tmp.delete()
        }
        val apk = File(dir, "shurufa-update.apk")
        if (!apk.exists()) return
        val archiveInfo = runCatching {
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        }.getOrNull()
        val archiveCode = if (archiveInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archiveInfo.longVersionCode else archiveInfo.versionCode.toLong()
        } else 0L
        val staleByTime = System.currentTimeMillis() - apk.lastModified() > 24L * 60L * 60L * 1000L
        if (archiveInfo == null || archiveCode <= BuildConfig.VERSION_CODE.toLong() || staleByTime) {
            apk.delete()
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(permIntent) }
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
    }

    /** 纯 Kotlin 语义化版本对比（如 "v1.0.0" > "0.4.0"）。 */
    fun isNewerVersion(remoteTag: String, localVersion: String): Boolean {
        val r = parseSemVer(remoteTag)
        val l = parseSemVer(localVersion)
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun parseSemVer(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return clean.split('.').map { it.toIntOrNull() ?: 0 }
    }

    private fun ImePreferences.CachedReleaseRaw.toReleaseInfo(): ReleaseInfo = ReleaseInfo(
        tagName = tagName,
        notes = notes,
        apkName = apkName,
        apkUrl = apkUrl,
        apkSizeBytes = apkSizeBytes,
        expectedSha256 = expectedSha256,
        hasUpdate = isNewerVersion(tagName, BuildConfig.VERSION_NAME)
    )
}
