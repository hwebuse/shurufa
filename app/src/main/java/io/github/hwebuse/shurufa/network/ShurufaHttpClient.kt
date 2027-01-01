package io.github.hwebuse.shurufa.network

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.data.NetworkAuditDbHelper
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 全局唯一的受审计 OkHttp 客户端与 Coil ImageLoader（强制共用同一套白名单与审计拦截器）。
 * 使用 addNetworkInterceptor 确保 302 重定向后的真实目标域名同样受到白名单强制校验。
 */
object ShurufaHttpClient {

    private const val MAX_DISK_CACHE_BYTES = 50L * 1024L * 1024L // 50MB 磁盘缓存上限

    @Volatile
    private var httpClientInstance: OkHttpClient? = null

    @Volatile
    private var imageLoaderInstance: ImageLoader? = null

    @Volatile
    private var auditDbInstance: NetworkAuditDbHelper? = null

    @Volatile
    private var cachedWhitelistConfig: WhitelistConfig? = null

    @Volatile
    private var prefListenerRef: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private fun currentWhitelistConfig(prefs: ImePreferences): WhitelistConfig {
        cachedWhitelistConfig?.let { return it }
        return synchronized(this) {
            cachedWhitelistConfig ?: prefs.load().toWhitelistConfig().also {
                cachedWhitelistConfig = it
                if (prefListenerRef == null) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                        if (key == null || key.startsWith("media_")) {
                            cachedWhitelistConfig = null
                        }
                    }
                    prefs.registerListener(listener)
                    prefListenerRef = listener
                }
            }
        }
    }

    fun auditDb(context: Context): NetworkAuditDbHelper {
        auditDbInstance?.let { return it }
        return synchronized(this) {
            auditDbInstance ?: NetworkAuditDbHelper(context.applicationContext).also {
                auditDbInstance = it
            }
        }
    }

    fun client(context: Context): OkHttpClient {
        httpClientInstance?.let { return it }
        return synchronized(this) {
            httpClientInstance ?: buildClient(context.applicationContext).also {
                httpClientInstance = it
            }
        }
    }

    fun imageLoader(context: Context): ImageLoader {
        imageLoaderInstance?.let { return it }
        return synchronized(this) {
            imageLoaderInstance ?: buildImageLoader(context.applicationContext).also {
                imageLoaderInstance = it
            }
        }
    }

    private fun buildClient(appContext: Context): OkHttpClient {
        val prefs = ImePreferences(appContext)
        val db = auditDb(appContext)

        val auditAndWhitelistInterceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url
            val host = url.host
            val isHttps = url.isHttps
            val redactedUrl = DomainWhitelist.redactSensitiveUrl(url.toString())
            val startNs = System.nanoTime()
            val nowMs = System.currentTimeMillis()
            val txBytes = runCatching { request.body?.contentLength() ?: 0L }.getOrDefault(0L)
                .coerceAtLeast(0L)

            val whitelistCfg = currentWhitelistConfig(prefs)
            if (!DomainWhitelist.isAllowed(host, isHttps, whitelistCfg)) {
                val msg = if (!isHttps) "已拦截非 HTTPS 请求: $host" else "域名未在白名单中: $host"
                db.append(
                    ts = nowMs,
                    method = request.method,
                    host = host,
                    urlRedacted = redactedUrl,
                    httpStatus = -1,
                    txBytes = txBytes,
                    rxBytes = 0L,
                    durationMs = (System.nanoTime() - startNs) / 1_000_000L,
                    allowed = false,
                    errorMsg = msg
                )
                throw IOException(msg)
            }

            var response: Response? = null
            try {
                response = chain.proceed(request)
                val headerLen = response.header("Content-Length")?.toLongOrNull() ?: -1L
                val rxBytes = response.body?.contentLength()?.takeIf { it >= 0L } ?: headerLen
                val durationMs = (System.nanoTime() - startNs) / 1_000_000L
                db.append(
                    ts = nowMs,
                    method = request.method,
                    host = host,
                    urlRedacted = redactedUrl,
                    httpStatus = response.code,
                    txBytes = txBytes,
                    rxBytes = rxBytes,
                    durationMs = durationMs,
                    allowed = true,
                    errorMsg = null
                )
                response
            } catch (e: IOException) {
                val durationMs = (System.nanoTime() - startNs) / 1_000_000L
                db.append(
                    ts = nowMs,
                    method = request.method,
                    host = host,
                    urlRedacted = redactedUrl,
                    httpStatus = response?.code ?: 0,
                    txBytes = txBytes,
                    rxBytes = 0L,
                    durationMs = durationMs,
                    allowed = true,
                    errorMsg = e.message ?: "网络异常"
                )
                throw e
            }
        }

        // 应用层预检：在 DNS 解析与 TCP 连接建立前直接拦截非白名单域名
        val preFlightWhitelistInterceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url
            val whitelistCfg = currentWhitelistConfig(prefs)
            if (!DomainWhitelist.isAllowed(url.host, url.isHttps, whitelistCfg)) {
                val msg = if (!url.isHttps) "已拦截非 HTTPS 请求: ${url.host}" else "域名未在白名单中: ${url.host}"
                db.append(
                    ts = System.currentTimeMillis(),
                    method = request.method,
                    host = url.host,
                    urlRedacted = DomainWhitelist.redactSensitiveUrl(url.toString()),
                    httpStatus = -1,
                    txBytes = 0L,
                    rxBytes = 0L,
                    durationMs = 0L,
                    allowed = false,
                    errorMsg = msg
                )
                throw IOException(msg)
            }
            chain.proceed(request)
        }

        return OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false) // 严禁静默重试
            .addInterceptor(preFlightWhitelistInterceptor)
            .addNetworkInterceptor(auditAndWhitelistInterceptor)
            .build()
    }

    private fun buildImageLoader(appContext: Context): ImageLoader {
        val cacheDir = File(appContext.cacheDir, "coil_cache")
        return ImageLoader.Builder(appContext)
            .okHttpClient { client(appContext) } // 强制绑定带白名单 + 审计的同一 OkHttpClient
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir)
                    .maxSizeBytes(MAX_DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(false)
            .build()
    }

    /** 关闭面板或 onFinishInputView 时立即取消全部在途请求，杜绝后台静默联网。 */
    fun cancelAllInFlight() {
        httpClientInstance?.dispatcher?.cancelAll()
    }

    /** 清理全部表情包磁盘缓存与 ChineseBQB 索引缓存。 */
    fun clearMediaCache(context: Context): Long {
        val appContext = context.applicationContext
        var cleared = 0L
        listOf(
            File(appContext.cacheDir, "coil_cache"),
            File(appContext.cacheDir, "stickers"),
            File(appContext.cacheDir, "media_index")
        ).forEach { dir ->
            if (dir.exists()) {
                cleared += dirSize(dir)
                dir.deleteRecursively()
            }
        }
        imageLoaderInstance?.memoryCache?.clear()
        return cleared
    }

    fun getMediaCacheBytes(context: Context): Long {
        val appContext = context.applicationContext
        return listOf(
            File(appContext.cacheDir, "coil_cache"),
            File(appContext.cacheDir, "stickers"),
            File(appContext.cacheDir, "media_index")
        ).sumOf { if (it.exists()) dirSize(it) else 0L }
    }

    private fun dirSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
