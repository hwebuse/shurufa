package io.github.hwebuse.shurufa.media

import android.content.Context
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * 1. 零隐私开源中文表情包索引源：zhaoolee/ChineseBQB
 *    拉取 JSON 索引后 100% 本地完成关键词过滤，搜索词绝不发送给第三方服务器。
 */
class ChineseBqbProvider(
    private val context: Context,
    private val prefs: ImePreferences
) : MediaSearchProvider {

    override val id = SOURCE_ID
    override val displayName = "ChineseBQB"

    override suspend fun search(keyword: String, page: Int): MediaResult = withContext(Dispatchers.IO) {
        val indexFile = File(context.cacheDir, "media_index/chinesebqb_github.json")
        if (!indexFile.exists() || indexFile.length() == 0L) {
            val fetched = fetchIndex(indexFile)
            if (fetched != null) return@withContext MediaResult.Error(fetched)
        }
        val jsonText = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrElse {
            return@withContext MediaResult.Error("读取本地表情索引失败：${it.message}")
        }
        val items = parseIndex(jsonText, keyword.trim(), page)
        MediaResult.Success(
            items = items,
            notice = if (items.isEmpty()) "本地索引未匹配到「$keyword」，可换个词或点右上刷新索引" else "本地离线匹配（搜索词未上传）"
        )
    }

    suspend fun refreshIndex(): MediaResult = withContext(Dispatchers.IO) {
        val indexFile = File(context.cacheDir, "media_index/chinesebqb_github.json")
        val err = fetchIndex(indexFile)
        if (err != null) {
            MediaResult.Error(err)
        } else {
            val jsonText = indexFile.readText(Charsets.UTF_8)
            MediaResult.Success(parseIndex(jsonText, "", 1), "索引已更新并缓存到本地")
        }
    }

    private fun fetchIndex(target: File): String? {
        val proxy = prefs.load().chineseBqbProxyPrefix.trim()
        val url = if (proxy.isNotEmpty()) {
            proxy.trimEnd('/') + "/" + RAW_INDEX_URL
        } else {
            RAW_INDEX_URL
        }
        val req = Request.Builder().url(url).get().build()
        return try {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return "拉取 ChineseBQB 索引失败（HTTP ${resp.code}）"
                }
                val body = resp.body?.string().orEmpty()
                if (body.length < 100) {
                    return "ChineseBQB 索引内容异常"
                }
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(body, Charsets.UTF_8)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                null
            }
        } catch (e: Exception) {
            "拉取 ChineseBQB 索引失败：${e.message ?: "网络错误"}"
        }
    }

    private fun parseIndex(jsonText: String, keyword: String, page: Int): List<MediaItem> {
        val proxy = prefs.load().chineseBqbProxyPrefix.trim()
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val kw = keyword.lowercase()
        val matched = ArrayList<MediaItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val category = obj.optString("category", "")
            val rawUrl = obj.optString("url", "")
            if (rawUrl.isEmpty()) continue
            if (kw.isNotEmpty() && !category.lowercase().contains(kw) && !rawUrl.lowercase().contains(kw)) {
                continue
            }
            val finalUrl = if (proxy.isNotEmpty() && rawUrl.startsWith("https://raw.githubusercontent.com/")) {
                proxy.trimEnd('/') + "/" + rawUrl
            } else {
                rawUrl
            }
            val title = category.ifEmpty { rawUrl.substringAfterLast('/') }
            matched.add(MediaItem(finalUrl, title, SOURCE_ID))
            if (matched.size >= 120) break
        }
        val pageSize = 36
        val start = ((page - 1).coerceAtLeast(0)) * pageSize
        if (start >= matched.size) return matched.take(pageSize)
        return matched.subList(start, (start + pageSize).coerceAtMost(matched.size))
    }

    companion object {
        const val SOURCE_ID = "chinesebqb"
        const val RAW_INDEX_URL = "https://raw.githubusercontent.com/zhaoolee/ChineseBQB/master/chinesebqb_github.json"
    }
}

/**
 * 2. 国内免费搜图源：接口盒子（cn.apihz.cn）
 *    支持 official (apihzbqb.php)、baidu (apihzbqbbaidu.php)、sogou (apihzbqbsougou.php)。
 *    内置 10 次/分钟前端滑动窗口节流，失败/超时直接提示不静默重试。
 */
class ApihzMediaProvider(
    private val context: Context,
    private val prefs: ImePreferences,
    private val secureStore: SecurePrefsStore
) : MediaSearchProvider {

    override val id = SOURCE_ID
    override val displayName = "接口盒子"

    override suspend fun search(keyword: String, page: Int): MediaResult = withContext(Dispatchers.IO) {
        val cfg = prefs.load()
        val apiId = secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_ID).orEmpty().trim()
        val apiKey = secureStore.getSecret(SecurePrefsStore.SECRET_APIHZ_KEY).orEmpty().trim()
        if (apiId.isEmpty() || apiKey.isEmpty()) {
            return@withContext MediaResult.Error("请先在设置页填写接口盒子 (apihz.cn) 的 id 与 key")
        }
        if (!rateLimiter.tryAcquire()) {
            val waitSec = rateLimiter.remainingWaitSeconds()
            return@withContext MediaResult.Error("已达接口盒子 10 次/分钟限流，请约 ${waitSec} 秒后再试")
        }

        val words = keyword.trim().take(10)
        val encoded = URLEncoder.encode(words, "UTF-8")
        val endpoint = when (cfg.apihzChannel) {
            "baidu" -> "https://cn.apihz.cn/api/img/apihzbqbbaidu.php"
            "sogou" -> "https://cn.apihz.cn/api/img/apihzbqbsougou.php"
            else -> "https://cn.apihz.cn/api/img/apihzbqb.php"
        }

        val url = buildString {
            append(endpoint)
            append("?id=").append(URLEncoder.encode(apiId, "UTF-8"))
            append("&key=").append(URLEncoder.encode(apiKey, "UTF-8"))
            if (cfg.apihzChannel == "official") {
                append("&type=").append(if (words.isEmpty()) "1" else "2")
                if (words.isNotEmpty()) append("&words=").append(encoded)
                append("&page=").append(page.coerceAtLeast(1))
                append("&limit=20")
            } else if (cfg.apihzChannel == "baidu") {
                append("&words=").append(encoded.ifEmpty { URLEncoder.encode("表情", "UTF-8") })
                append("&page=").append(page.coerceAtLeast(1))
                append("&limit=20")
            } else {
                append("&words=").append(encoded.ifEmpty { URLEncoder.encode("表情", "UTF-8") })
                append("&page=").append(page.coerceAtLeast(1))
            }
        }

        val req = Request.Builder().url(url).get().build()
        try {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext MediaResult.Error("接口盒子请求失败（HTTP ${resp.code}）")
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val code = json.optInt("code", 0)
                if (code != 200) {
                    val msg = json.optString("msg", "接口返回异常（code=$code）")
                    return@withContext MediaResult.Error(msg)
                }
                val res = json.optJSONArray("res") ?: JSONArray()
                val items = ArrayList<MediaItem>(res.length())
                for (i in 0 until res.length()) {
                    val imgUrl = res.optString(i, "").trim()
                    if (imgUrl.startsWith("http://") || imgUrl.startsWith("https://")) {
                        items.add(MediaItem(imgUrl, words.ifEmpty { "随机表情" }, SOURCE_ID))
                    }
                }
                MediaResult.Success(items, if (items.isEmpty()) "未搜到相关表情包" else null)
            }
        } catch (e: Exception) {
            MediaResult.Error("接口盒子请求超时或被白名单拦截：${e.message ?: "网络异常"}")
        }
    }

    companion object {
        const val SOURCE_ID = "apihz"
        private val rateLimiter = SlidingWindowRateLimiter(maxPerWindow = 10, windowMs = 60_000L)
    }
}

/**
 * 3. 自定义 REST / 静态 JSON 索引源。
 */
class CustomMediaProvider(
    private val context: Context,
    private val prefs: ImePreferences
) : MediaSearchProvider {

    override val id = SOURCE_ID
    override val displayName = "自定义源"

    override suspend fun search(keyword: String, page: Int): MediaResult = withContext(Dispatchers.IO) {
        val cfg = prefs.load()
        val template = cfg.customSourceUrl.trim()
        if (template.isEmpty()) {
            return@withContext MediaResult.Error("请先在设置页填写自定义图源 URL")
        }
        val encoded = URLEncoder.encode(keyword.trim(), "UTF-8")
        val finalUrl = template
            .replace("{query}", encoded)
            .replace("{page}", page.coerceAtLeast(1).toString())

        val req = Request.Builder().url(finalUrl).get().build()
        try {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext MediaResult.Error("自定义源请求失败（HTTP ${resp.code}）")
                }
                val body = resp.body?.string().orEmpty()
                val path = cfg.customSourceJsonPath.trim().ifEmpty { "res" }
                val items = extractItemsByPath(body, path, keyword.trim())
                MediaResult.Success(items, if (items.isEmpty()) "自定义源未解析到匹配图片" else null)
            }
        } catch (e: Exception) {
            MediaResult.Error("自定义源请求失败：${e.message ?: "网络异常"}")
        }
    }

    companion object {
        const val SOURCE_ID = "custom"

        /**
         * 支持简易路径：如 "res"、"data.items"、"data[].url"（或自动兼容 ChineseBQB 格式）。
         */
        fun extractItemsByPath(jsonText: String, path: String, keyword: String): List<MediaItem> {
            val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
            val out = ArrayList<MediaItem>()
            val kw = keyword.lowercase()

            // 支持 "a.b[].url"
            val parts = path.split(".").filter { it.isNotEmpty() }
            var current: Any? = root
            for (idx in parts.indices) {
                val part = parts[idx]
                if (part.endsWith("[]")) {
                    val key = part.removeSuffix("[]")
                    val arr = (current as? JSONObject)?.optJSONArray(key) ?: return emptyList()
                    val rest = parts.drop(idx + 1)
                    for (i in 0 until arr.length()) {
                        val el = arr.opt(i)
                        if (rest.isEmpty() && el is String && el.startsWith("http")) {
                            out.add(MediaItem(el, keyword.ifEmpty { "自定义" }, SOURCE_ID))
                        } else if (el is JSONObject) {
                            var sub: Any? = el
                            for (r in rest) sub = (sub as? JSONObject)?.opt(r)
                            val u = sub as? String
                            val cat = el.optString("category", el.optString("title", ""))
                            if (!u.isNullOrEmpty() && u.startsWith("http")) {
                                if (kw.isEmpty() || cat.isEmpty() || cat.lowercase().contains(kw) || u.lowercase().contains(kw)) {
                                    out.add(MediaItem(u, cat.ifEmpty { keyword.ifEmpty { "自定义" } }, SOURCE_ID))
                                }
                            }
                        }
                    }
                    return out.take(60)
                }
                current = (current as? JSONObject)?.opt(part)
            }

            if (current is JSONArray) {
                for (i in 0 until current.length()) {
                    val el = current.opt(i)
                    when (el) {
                        is String -> if (el.startsWith("http")) out.add(MediaItem(el, keyword.ifEmpty { "自定义" }, SOURCE_ID))
                        is JSONObject -> {
                            val u = el.optString("url", "")
                            val cat = el.optString("category", el.optString("title", ""))
                            if (u.startsWith("http") && (kw.isEmpty() || cat.isEmpty() || cat.lowercase().contains(kw) || u.lowercase().contains(kw))) {
                                out.add(MediaItem(u, cat.ifEmpty { keyword.ifEmpty { "自定义" } }, SOURCE_ID))
                            }
                        }
                    }
                    if (out.size >= 60) break
                }
            }
            return out
        }
    }
}
