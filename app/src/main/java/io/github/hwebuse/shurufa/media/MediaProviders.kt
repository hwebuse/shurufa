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
 *    主源使用官方开放数据源 https://zhaoolee.com/ChineseBQB/catalog/search.json
 *    （5,887+ 表情、无 GitHub API 60次/时限流、自带 WebP 缩略图 thumb 与原图/动图 src）；
 *    主源不可达时自动回退到 GitHub Trees API 全量索引。
 *    关键词匹配 100% 在手机端本地完成，搜索词绝不上传第三方。
 */
class ChineseBqbProvider(
    private val context: Context,
    private val prefs: ImePreferences
) : MediaSearchProvider {

    override val id = SOURCE_ID
    override val displayName = "ChineseBQB"

    override suspend fun search(keyword: String, page: Int): MediaResult = withContext(Dispatchers.IO) {
        val indexFile = File(context.cacheDir, INDEX_CACHE_PATH)
        if (!indexFile.exists() || indexFile.length() < 100L) {
            val fetched = fetchOfficialThenFallback(indexFile)
            if (fetched != null) return@withContext MediaResult.Error(fetched)
        }
        val jsonText = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrElse {
            return@withContext MediaResult.Error("读取本地表情索引失败：${it.message}")
        }
        val items = parseCachedIndex(jsonText, keyword.trim(), page)
        val indexMeta = formatLocalIndexMeta(indexFile, jsonText)
        val notice = if (items.isEmpty()) {
            "本地索引未匹配到「$keyword」，可换个词或点右上刷新"
        } else {
            "本地匹配（搜索词未上传）· $indexMeta"
        }
        MediaResult.Success(items = items, notice = notice)
    }

    private fun formatLocalIndexMeta(indexFile: File, jsonText: String): String {
        val count = runCatching { JSONObject(jsonText).optJSONArray("data")?.length() ?: 0 }.getOrDefault(0)
        val date = java.text.SimpleDateFormat("MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date(indexFile.lastModified()))
        return "${count}条/$date"
    }

    suspend fun refreshIndex(): MediaResult = withContext(Dispatchers.IO) {
        val indexFile = File(context.cacheDir, INDEX_CACHE_PATH)
        val err = fetchOfficialThenFallback(indexFile)
        if (err != null) {
            MediaResult.Error(err)
        } else {
            val jsonText = indexFile.readText(Charsets.UTF_8)
            val count = runCatching { JSONObject(jsonText).optJSONArray("data")?.length() ?: 0 }.getOrDefault(0)
            MediaResult.Success(parseCachedIndex(jsonText, "", 1), "已更新 $count 张本地索引")
        }
    }

    private fun fetchOfficialThenFallback(target: File): String? {
        val officialErr = fetchOfficialCatalog(target)
        if (officialErr == null) return null
        val fallbackErr = fetchGitHubTreeFallback(target)
        return if (fallbackErr == null) null else "$officialErr；回退失败：$fallbackErr"
    }

    private fun fetchOfficialCatalog(target: File): String? {
        val req = Request.Builder()
            .url(OFFICIAL_SEARCH_JSON_URL)
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return "拉取官方索引失败（HTTP ${resp.code}）"
                }
                val body = resp.body?.string().orEmpty()
                val compact = buildCompactIndexFromOfficialSearch(body)
                    ?: return "官方索引格式解析异常"
                writeAtomically(target, compact)
                null
            }
        } catch (e: Exception) {
            "拉取官方索引失败：${e.message ?: "网络错误"}"
        }
    }

    private fun fetchGitHubTreeFallback(target: File): String? {
        val req = Request.Builder()
            .url(GITHUB_TREE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .get()
            .build()
        return try {
            ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return "HTTP ${resp.code}"
                }
                val body = resp.body?.string().orEmpty()
                val compact = buildCompactIndexFromGitTree(body)
                    ?: return "目录树解析异常"
                writeAtomically(target, compact)
                null
            }
        } catch (e: Exception) {
            e.message ?: "网络错误"
        }
    }

    private fun writeAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun parseCachedIndex(jsonText: String, keyword: String, page: Int): List<MediaItem> {
        val proxy = prefs.load().chineseBqbProxyPrefix.trim().trimEnd('/')
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val kw = keyword.lowercase()
        val matched = ArrayList<MediaItem>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val searchText = obj.optString("q", "")
            val title = obj.optString("t", "")
            val rawUrl = obj.optString("u", "")
            val rawThumb = obj.optString("th", "").takeIf { it.isNotEmpty() }
            if (rawUrl.isEmpty()) continue

            if (kw.isNotEmpty() && !searchText.lowercase().contains(kw) && !title.lowercase().contains(kw)) {
                continue
            }

            // 仅对 raw.githubusercontent.com 应用用户加速代理前缀
            val finalUrl = if (proxy.isNotEmpty() && rawUrl.startsWith("https://raw.githubusercontent.com/")) {
                "$proxy/$rawUrl"
            } else rawUrl
            val finalThumb = rawThumb?.let { th ->
                if (proxy.isNotEmpty() && th.startsWith("https://raw.githubusercontent.com/")) "$proxy/$th" else th
            }
            val animated = obj.optBoolean("a", finalUrl.lowercase().endsWith(".gif"))
            matched.add(MediaItem(finalUrl, title.ifEmpty { "表情" }, SOURCE_ID, isGifHint = animated, thumbUrl = finalThumb))
            if (matched.size >= 160) break
        }
        val pageSize = 36
        val start = (page - 1).coerceAtLeast(0) * pageSize
        if (start >= matched.size) return matched.take(pageSize)
        return matched.subList(start, (start + pageSize).coerceAtMost(matched.size))
    }

    companion object {
        const val SOURCE_ID = "chinesebqb"
        private const val INDEX_CACHE_PATH = "media_index/chinesebqb_catalog_v3.json"
        const val OFFICIAL_BASE_URL = "https://zhaoolee.com/ChineseBQB/"
        const val OFFICIAL_SEARCH_JSON_URL = "https://zhaoolee.com/ChineseBQB/catalog/search.json"
        const val GITHUB_TREE_API_URL =
            "https://api.github.com/repos/zhaoolee/ChineseBQB/git/trees/master?recursive=1"
        private const val RAW_BASE_URL =
            "https://raw.githubusercontent.com/zhaoolee/ChineseBQB/master/"
        private val IMAGE_EXTS = setOf("gif", "png", "jpg", "jpeg", "webp")

        /**
         * 解析官方 https://zhaoolee.com/ChineseBQB/catalog/search.json 数组为精简本地索引。
         */
        fun buildCompactIndexFromOfficialSearch(searchJson: String): String? {
            val arr = runCatching { JSONArray(searchJson) }.getOrNull() ?: return null
            val data = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val src = item.optString("src", "").trimStart('/')
                if (src.isEmpty()) continue
                val thumb = item.optString("thumb", "").trimStart('/')
                val label = item.optString("label", "")
                val name = item.optString("name", "")
                val catTitle = item.optString("categoryTitle", "")
                val folder = item.optString("folder", "")
                val animated = item.optBoolean("animated", src.lowercase().endsWith(".gif"))
                val searchText = "$catTitle $folder $label $name".trim()

                data.put(
                    JSONObject()
                        .put("u", OFFICIAL_BASE_URL + src)
                        .put("th", if (thumb.isNotEmpty()) OFFICIAL_BASE_URL + thumb else "")
                        .put("t", label.ifEmpty { name }.ifEmpty { catTitle })
                        .put("q", searchText)
                        .put("a", animated)
                )
            }
            if (data.length() == 0) return null
            return JSONObject().put("data", data).toString()
        }

        /**
         * 备用方案：解析 GitHub Trees API 全量文件树为同一精简格式。
         */
        fun buildCompactIndexFromGitTree(treeJson: String): String? {
            val root = runCatching { JSONObject(treeJson) }.getOrNull() ?: return null
            val tree = root.optJSONArray("tree") ?: return null
            val data = JSONArray()
            for (i in 0 until tree.length()) {
                val node = tree.optJSONObject(i) ?: continue
                if (node.optString("type") != "blob") continue
                val path = node.optString("path", "")
                val ext = path.substringAfterLast('.', "").lowercase()
                if (ext !in IMAGE_EXTS) continue
                val title = path.substringAfterLast('/')
                data.put(
                    JSONObject()
                        .put("u", buildRawUrl(path))
                        .put("th", "")
                        .put("t", title)
                        .put("q", path)
                        .put("a", ext == "gif")
                )
            }
            if (data.length() == 0) return null
            return JSONObject().put("data", data).toString()
        }

        fun buildRawUrl(repoPath: String): String {
            val encodedPath = repoPath.split('/')
                .joinToString("/") { seg ->
                    URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
                }
            return RAW_BASE_URL + encodedPath
        }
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

        fun extractItemsByPath(jsonText: String, path: String, keyword: String): List<MediaItem> {
            val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
            val out = ArrayList<MediaItem>()
            val kw = keyword.lowercase()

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
