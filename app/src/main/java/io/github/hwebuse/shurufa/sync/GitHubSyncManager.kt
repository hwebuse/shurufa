package io.github.hwebuse.shurufa.sync

import android.content.Context
import android.util.Base64
import io.github.hwebuse.shurufa.config.ImePreferences
import io.github.hwebuse.shurufa.config.KeyboardThemePreset
import io.github.hwebuse.shurufa.config.OneHandMode
import io.github.hwebuse.shurufa.data.ClipboardDbHelper
import io.github.hwebuse.shurufa.data.ClipboardItem
import io.github.hwebuse.shurufa.data.FavoriteSticker
import io.github.hwebuse.shurufa.data.FavoriteStickersDbHelper
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.engine.UserFreqRecord
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import io.github.hwebuse.shurufa.security.SecurePrefsStore
import io.github.hwebuse.shurufa.update.UpdateCheckPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * GitHub 私有数据仓同步管理器（可配置仓库名，默认 hwebuse/shurufa_data）。
 * - 仅手动触发（绝不静默后台同步）
 * - 使用 Fine-grained PAT（Android Keystore 加密存储）
 * - 可选 PBKDF2 + AES-256-GCM 端到端加密
 * - 严格排除：普通剪贴板历史、只读基础词库、所有 Token / API Key / 同步口令
 */
class GitHubSyncManager(
    private val context: Context,
    private val prefs: ImePreferences,
    private val secureStore: SecurePrefsStore
) {

    data class SyncSummary(val success: Boolean, val message: String)

    private data class RemoteFile(val content: String?, val sha: String?)

    suspend fun uploadAll(repoInput: String = prefs.load().githubSyncRepo): SyncSummary = withContext(Dispatchers.IO) {
        val repo = normalizeRepo(repoInput)
            ?: return@withContext SyncSummary(false, "同步仓库格式不正确，请填写「用户名/仓库名」（如 alice/shurufa_data）")
        val pat = secureStore.getSecret(SecurePrefsStore.SECRET_GITHUB_PAT).orEmpty().trim()
        if (pat.isEmpty()) {
            return@withContext SyncSummary(false, "请先填写仅授权 $repo 的 Fine-grained PAT（不用同步可直接忽略）")
        }
        val passphrase = secureStore.getSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE)
        val userDb = UserDictHelper(context)
        val clipDb = ClipboardDbHelper(context)
        val favDb = FavoriteStickersDbHelper(context)

        try {
            val files = mapOf(
                FILE_USER_FREQ to encodeUserFreq(userDb.exportAllUserFreq()),
                FILE_CUSTOM_PHRASES to encodeCustomPhrases(userDb.exportAllCustomPhrases()),
                FILE_PINNED_CLIPS to encodePinnedClips(clipDb.listPinnedOnly()),
                FILE_SETTINGS to encodeSafeSettings(),
                FILE_FAV_STICKERS to encodeFavoriteStickers(favDb.listAllIncludingDeleted()),
                FILE_NEXT_WORDS to encodeNextWords(userDb.exportAllNextWords())
            )
            val encryptedTag = if (passphrase.isNullOrBlank()) "明文私有仓" else "AES-256-GCM 端到端加密"
            for ((name, plainJson) in files) {
                val payload = SyncCrypto.wrapIfPassphraseSet(plainJson, passphrase)
                val existingSha = getRemoteFile(repo, name, pat).sha
                val err = putRemoteFile(repo, name, payload, existingSha, pat, "sync: update $name")
                if (err != null) return@withContext SyncSummary(false, err)
            }
            SyncSummary(true, "已上传 ${files.size} 份同步文件至 $repo（$encryptedTag）")
        } catch (e: Exception) {
            SyncSummary(false, UpdateCheckPolicy.friendlyNetworkError(e, "上传失败"))
        } finally {
            userDb.close()
            clipDb.close()
            favDb.close()
        }
    }

    suspend fun pullAndMerge(repoInput: String = prefs.load().githubSyncRepo): SyncSummary = withContext(Dispatchers.IO) {
        val repo = normalizeRepo(repoInput)
            ?: return@withContext SyncSummary(false, "同步仓库格式不正确，请填写「用户名/仓库名」（如 alice/shurufa_data）")
        val pat = secureStore.getSecret(SecurePrefsStore.SECRET_GITHUB_PAT).orEmpty().trim()
        if (pat.isEmpty()) {
            return@withContext SyncSummary(false, "请先填写仅授权 $repo 的 Fine-grained PAT（不用同步可直接忽略）")
        }
        val passphrase = secureStore.getSecret(SecurePrefsStore.SECRET_SYNC_PASSPHRASE)
        val userDb = UserDictHelper(context)
        val clipDb = ClipboardDbHelper(context)
        val favDb = FavoriteStickersDbHelper(context)

        try {
            var mergedFiles = 0
            // 1. user_freq.json
            getRemoteFile(repo, FILE_USER_FREQ, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                val merged = SyncMerger.mergeUserFreq(userDb.exportAllUserFreq(), decodeUserFreq(plain))
                userDb.replaceUserFreq(merged)
                mergedFiles++
            }
            // 2. custom_phrases.json
            getRemoteFile(repo, FILE_CUSTOM_PHRASES, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                val merged = SyncMerger.mergeCustomPhrases(userDb.exportAllCustomPhrases(), decodeCustomPhrases(plain))
                userDb.replaceCustomPhrases(merged)
                mergedFiles++
            }
            // 3. pinned_clips.json（仅置顶收藏）
            getRemoteFile(repo, FILE_PINNED_CLIPS, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                val merged = SyncMerger.mergePinnedClips(clipDb.listPinnedOnly(), decodePinnedClips(plain))
                for (item in merged) clipDb.upsertPinned(item.content, item.createdTs)
                mergedFiles++
            }
            // 4. settings.json（仅非敏感偏好）
            getRemoteFile(repo, FILE_SETTINGS, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                applySafeSettings(plain)
                mergedFiles++
            }
            // 5. favorite_stickers.json（仅元数据与 URL）
            getRemoteFile(repo, FILE_FAV_STICKERS, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                val merged = SyncMerger.mergeFavoriteStickers(favDb.listAllIncludingDeleted(), decodeFavoriteStickers(plain))
                favDb.upsertMerged(merged)
                mergedFiles++
            }
            // 6. next_word_freq.json（本地二元联想学习）
            getRemoteFile(repo, FILE_NEXT_WORDS, pat).content?.let { raw ->
                val plain = SyncCrypto.unwrapIfEncrypted(raw, passphrase)
                val merged = SyncMerger.mergeNextWords(userDb.exportAllNextWords(), decodeNextWords(plain))
                userDb.replaceNextWords(merged)
                mergedFiles++
            }

            if (mergedFiles == 0) {
                SyncSummary(true, "远端 $repo 尚无同步文件，可先点击「立即上传」")
            } else {
                SyncSummary(true, "已拉取并智能合并 $mergedFiles 份同步文件")
            }
        } catch (e: javax.crypto.AEADBadTagException) {
            SyncSummary(false, "端到端解密失败：同步口令错误或远端数据被篡改")
        } catch (e: Exception) {
            SyncSummary(false, UpdateCheckPolicy.friendlyNetworkError(e, "拉取合并失败"))
        } finally {
            userDb.close()
            clipDb.close()
            favDb.close()
        }
    }

    private fun getRemoteFile(repo: String, path: String, pat: String): RemoteFile {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/contents/$path")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $pat")
            .get()
            .build()
        ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
            if (resp.code == 404) return RemoteFile(null, null)
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException(friendlyHttpAuthError(resp.code, repo))
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("读取 $path 失败（HTTP ${resp.code}）")
            }
            val json = JSONObject(resp.body?.string().orEmpty())
            val sha = json.optString("sha").takeIf { it.isNotEmpty() }
            val b64 = json.optString("content", "").replace("\n", "").replace("\r", "")
            val decoded = if (b64.isNotEmpty()) String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8) else null
            return RemoteFile(decoded, sha)
        }
    }

    private fun putRemoteFile(
        repo: String,
        path: String,
        contentUtf8: String,
        existingSha: String?,
        pat: String,
        commitMsg: String
    ): String? {
        val b64 = Base64.encodeToString(contentUtf8.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val bodyJson = JSONObject()
            .put("message", commitMsg)
            .put("content", b64)
        if (!existingSha.isNullOrEmpty()) {
            bodyJson.put("sha", existingSha)
        }
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/contents/$path")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $pat")
            .put(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
            return when {
                resp.isSuccessful -> null
                resp.code == 409 -> "写入 $path 冲突（HTTP 409），请先点「拉取合并」后再上传"
                resp.code == 404 -> "上传失败（HTTP 404）：未找到私有仓 $repo，请确认仓库名正确且 PAT 已授权该仓库"
                resp.code == 401 || resp.code == 403 -> friendlyHttpAuthError(resp.code, repo)
                else -> "上传 $path 失败（HTTP ${resp.code}）"
            }
        }
    }

    private fun encodeUserFreq(list: List<UserFreqRecord>): String {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("mode", r.mode)
                    .put("code", r.code)
                    .put("word", r.word)
                    .put("freq", r.freq)
                    .put("lastUsedTs", r.lastUsedTs)
                    .put("pinned", r.pinned)
                    .put("updatedTs", r.updatedTs)
                    .put("deleted", r.deleted)
            )
        }
        return JSONObject().put("items", arr).toString()
    }

    private fun decodeUserFreq(jsonText: String): List<UserFreqRecord> {
        val arr = JSONObject(jsonText).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    UserFreqRecord(
                        mode = o.getString("mode"),
                        code = o.getString("code"),
                        word = o.getString("word"),
                        freq = o.optInt("freq", 1),
                        lastUsedTs = o.optLong("lastUsedTs", 0L),
                        pinned = o.optBoolean("pinned", false),
                        updatedTs = o.optLong("updatedTs", 0L),
                        deleted = o.optBoolean("deleted", false)
                    )
                )
            }
        }
    }

    private fun encodeCustomPhrases(list: List<UserDictHelper.CustomPhraseRecord>): String {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("abbr", r.abbr)
                    .put("content", r.content)
                    .put("updatedTs", r.updatedTs)
                    .put("deleted", r.deleted)
            )
        }
        return JSONObject().put("items", arr).toString()
    }

    private fun decodeCustomPhrases(jsonText: String): List<UserDictHelper.CustomPhraseRecord> {
        val arr = JSONObject(jsonText).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    UserDictHelper.CustomPhraseRecord(
                        abbr = o.getString("abbr"),
                        content = o.getString("content"),
                        updatedTs = o.optLong("updatedTs", 0L),
                        deleted = o.optBoolean("deleted", false)
                    )
                )
            }
        }
    }

    private fun encodePinnedClips(list: List<ClipboardItem>): String {
        val arr = JSONArray()
        for (item in list) {
            if (!item.pinned) continue // 二次防线：严禁普通剪贴板外泄
            arr.put(JSONObject().put("content", item.content).put("createdTs", item.createdTs))
        }
        return JSONObject().put("items", arr).toString()
    }

    private fun decodePinnedClips(jsonText: String): List<ClipboardItem> {
        val arr = JSONObject(jsonText).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(ClipboardItem(0L, o.getString("content"), o.optLong("createdTs", 0L), pinned = true))
            }
        }
    }

    /** 仅导出非敏感 UI/输入引擎偏好，严格排除 Token / API Key / 同步口令 */
    private fun encodeSafeSettings(): String {
        val c = prefs.load()
        return JSONObject()
            .put("heightScalePercent", c.heightScalePercent)
            .put("bottomPaddingExtraDp", c.bottomPaddingExtraDp)
            .put("hapticEnabled", c.hapticEnabled)
            .put("systemHapticMode", c.systemHapticMode)
            .put("hapticDurationMs", c.hapticDurationMs)
            .put("swipeUpThresholdDp", c.swipeUpThresholdDp)
            .put("showSwipeHints", c.showSwipeHints)
            .put("uppercaseKeycaps", c.uppercaseKeycaps)
            .put("showKeyPopup", c.showKeyPopup)
            .put("autoPairChinesePunct", c.autoPairChinesePunct)
            .put("oneHandMode", c.oneHandMode.value)
            .put("inputMode", c.inputMode.value)
            .put("protectLevel1", c.protectLevel1ShortCode)
            .put("protectLevel2", c.protectLevel2ShortCode)
            .put("autoCommit4", c.autoCommit4Code)
            .put("pushCommit5", c.pushCommit5Code)
            .put("showWubiHint", c.showWubiReverseHint)
            .put("pureWubiZReverse", c.pureWubiZReversePinyin)
            .put("fuzzyInitials", c.fuzzyInitials)
            .put("fuzzyFinals", c.fuzzyFinals)
            .put("emojiSuggest", c.emojiSuggestEnabled)
            .put("nextWordPred", c.nextWordPredictionEnabled)
            .put("keyboardTheme", c.keyboardThemePreset.value)
            .put("swipeOverrides", c.swipeSymbolMap.serializeOverrides())
            .toString()
    }

    private fun applySafeSettings(jsonText: String) {
        val o = JSONObject(jsonText)
        if (o.has("heightScalePercent")) prefs.setHeightScalePercent(o.getInt("heightScalePercent"))
        if (o.has("bottomPaddingExtraDp")) prefs.setBottomPaddingExtraDp(o.getInt("bottomPaddingExtraDp"))
        if (o.has("hapticEnabled")) prefs.setHapticEnabled(o.getBoolean("hapticEnabled"))
        if (o.has("systemHapticMode")) prefs.setSystemHapticMode(o.getBoolean("systemHapticMode"))
        if (o.has("hapticDurationMs")) prefs.setHapticDurationMs(o.getInt("hapticDurationMs"))
        if (o.has("swipeUpThresholdDp")) prefs.setSwipeUpThresholdDp(o.getInt("swipeUpThresholdDp"))
        if (o.has("showSwipeHints")) prefs.setShowSwipeHints(o.getBoolean("showSwipeHints"))
        if (o.has("uppercaseKeycaps")) prefs.setUppercaseKeycaps(o.getBoolean("uppercaseKeycaps"))
        if (o.has("showKeyPopup")) prefs.setShowKeyPopup(o.getBoolean("showKeyPopup"))
        if (o.has("autoPairChinesePunct")) prefs.setAutoPairChinesePunct(o.getBoolean("autoPairChinesePunct"))
        if (o.has("oneHandMode")) prefs.setOneHandMode(OneHandMode.fromValue(o.getInt("oneHandMode")))
        if (o.has("inputMode")) prefs.setInputMode(InputMode.fromValue(o.getInt("inputMode")))
        if (o.has("protectLevel1")) prefs.setProtectLevel1ShortCode(o.getBoolean("protectLevel1"))
        if (o.has("protectLevel2")) prefs.setProtectLevel2ShortCode(o.getBoolean("protectLevel2"))
        if (o.has("autoCommit4")) prefs.setAutoCommit4Code(o.getBoolean("autoCommit4"))
        if (o.has("pushCommit5")) prefs.setPushCommit5Code(o.getBoolean("pushCommit5"))
        if (o.has("showWubiHint")) prefs.setShowWubiReverseHint(o.getBoolean("showWubiHint"))
        if (o.has("pureWubiZReverse")) prefs.setPureWubiZReversePinyin(o.getBoolean("pureWubiZReverse"))
        if (o.has("fuzzyInitials")) prefs.setFuzzyInitials(o.getBoolean("fuzzyInitials"))
        if (o.has("fuzzyFinals")) prefs.setFuzzyFinals(o.getBoolean("fuzzyFinals"))
        if (o.has("emojiSuggest")) prefs.setEmojiSuggestEnabled(o.getBoolean("emojiSuggest"))
        if (o.has("nextWordPred")) prefs.setNextWordPredictionEnabled(o.getBoolean("nextWordPred"))
        if (o.has("keyboardTheme")) prefs.setKeyboardThemePreset(KeyboardThemePreset.fromValue(o.getInt("keyboardTheme")))
        if (o.has("swipeOverrides")) prefs.setSwipeSymbolOverridesRaw(o.getString("swipeOverrides"))
    }

    private fun encodeFavoriteStickers(list: List<FavoriteSticker>): String {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject()
                    .put("url", s.url)
                    .put("title", s.title)
                    .put("sourceId", s.sourceId)
                    .put("updatedTs", s.updatedTs)
                    .put("deleted", s.deleted)
            )
        }
        return JSONObject().put("items", arr).toString()
    }

    private fun decodeFavoriteStickers(jsonText: String): List<FavoriteSticker> {
        val arr = JSONObject(jsonText).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    FavoriteSticker(
                        url = o.getString("url"),
                        title = o.optString("title", ""),
                        sourceId = o.optString("sourceId", ""),
                        updatedTs = o.optLong("updatedTs", 0L),
                        deleted = o.optBoolean("deleted", false)
                    )
                )
            }
        }
    }

    private fun encodeNextWords(list: List<UserDictHelper.NextWordRecord>): String {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject()
                    .put("prev", r.prevWord)
                    .put("next", r.nextWord)
                    .put("freq", r.freq)
                    .put("lastUsedTs", r.lastUsedTs)
                    .put("updatedTs", r.updatedTs)
                    .put("deleted", r.deleted)
            )
        }
        return JSONObject().put("items", arr).toString()
    }

    private fun decodeNextWords(jsonText: String): List<UserDictHelper.NextWordRecord> {
        val arr = JSONObject(jsonText).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    UserDictHelper.NextWordRecord(
                        prevWord = o.getString("prev"),
                        nextWord = o.getString("next"),
                        freq = o.optInt("freq", 1),
                        lastUsedTs = o.optLong("lastUsedTs", 0L),
                        updatedTs = o.optLong("updatedTs", 0L),
                        deleted = o.optBoolean("deleted", false)
                    )
                )
            }
        }
    }

    companion object {
        const val DEFAULT_DATA_REPO = "hwebuse/shurufa_data"
        private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        /** 规范化并校验 GitHub 同步仓库地址（支持 owner/repo 或完整 https://github.com/owner/repo URL）。 */
        fun normalizeRepo(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            s = s.removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .trimEnd('/')
                .removeSuffix(".git")
            return s.takeIf { REPO_SLUG_REGEX.matches(it) }
        }

        internal fun friendlyHttpAuthError(code: Int, repo: String): String = when (code) {
            401 -> "鉴权失败（HTTP 401）：PAT 可能已过期、被撤销或填写有误，请重新生成仅授权 $repo 的 Fine-grained PAT"
            403 -> "无权限或触发限流（HTTP 403）：请确认 PAT 未过期且已授 $repo 的 Contents: Read and write 权限，或稍后再试"
            else -> "GitHub 鉴权失败（HTTP $code），请检查 PAT 权限与仓库设置"
        }

        private const val FILE_USER_FREQ = "user_freq.json"
        private const val FILE_CUSTOM_PHRASES = "custom_phrases.json"
        private const val FILE_PINNED_CLIPS = "pinned_clips.json"
        private const val FILE_SETTINGS = "settings.json"
        private const val FILE_FAV_STICKERS = "favorite_stickers.json"
        private const val FILE_NEXT_WORDS = "next_word_freq.json"
    }
}
