package io.github.hwebuse.shurufa.config

import android.content.Context
import android.content.SharedPreferences
import io.github.hwebuse.shurufa.engine.InputMode
import io.github.hwebuse.shurufa.engine.QueryOptions
import io.github.hwebuse.shurufa.ime.SwipeSymbolMap
import io.github.hwebuse.shurufa.network.WhitelistConfig

enum class OneHandMode(val value: Int, val label: String) {
    OFF(0, "关闭"),
    LEFT(1, "靠左"),
    RIGHT(2, "靠右");

    companion object {
        fun fromValue(value: Int): OneHandMode =
            entries.firstOrNull { it.value == value } ?: OFF
    }
}

data class ImeConfig(
    val heightScalePercent: Int = 100,
    val bottomPaddingExtraDp: Int = 8,
    val hapticEnabled: Boolean = true,
    val systemHapticMode: Boolean = false,
    val hapticDurationMs: Int = 12,
    val swipeUpThresholdDp: Int = 22,
    val showSwipeHints: Boolean = true,
    val uppercaseKeycaps: Boolean = true,
    val showKeyPopup: Boolean = true,
    val autoPairChinesePunct: Boolean = false,
    val oneHandMode: OneHandMode = OneHandMode.OFF,
    val chineseMode: Boolean = true,
    val traditionalMode: Boolean = false,
    val inputMode: InputMode = InputMode.MIXED,
    val protectLevel1ShortCode: Boolean = true,
    val protectLevel2ShortCode: Boolean = false,
    val autoCommit4Code: Boolean = true,
    val pushCommit5Code: Boolean = true,
    val showWubiReverseHint: Boolean = true,
    val pureWubiZReversePinyin: Boolean = false,
    val fuzzyInitials: Boolean = false,
    val fuzzyFinals: Boolean = false,
    val emojiSuggestEnabled: Boolean = true,
    val nextWordPredictionEnabled: Boolean = true,
    val keyboardThemePreset: KeyboardThemePreset = KeyboardThemePreset.DEFAULT,
    val swipeSymbolMap: SwipeSymbolMap = SwipeSymbolMap.default(),
    // 阶段 4 图源配置（非敏感参数；API Key/ID 存 SecurePrefsStore）
    val apihzEnabled: Boolean = false,
    val apihzChannel: String = "official", // official | baidu | sogou
    val chineseBqbEnabled: Boolean = true,
    val chineseBqbProxyPrefix: String = "",
    val customSourceEnabled: Boolean = false,
    val customSourceUrl: String = "",
    val customSourceJsonPath: String = "res",
    val extraImageHosts: String = "",
    val allowHttpForCustomHost: Boolean = false,
    val githubSyncRepo: String = "hwebuse/shurufa_data",
    // 前台打开设置页时的更新检查配置（默认关闭，仅本地保存，不参与同步）
    val updateCheckIntervalDays: Int = 0,
    val lastUpdateCheckTs: Long = 0L,
    val lastUpdateCheckFailedTs: Long = 0L,
    val updateCheckEtag: String = "",
    val skippedUpdateTag: String = ""
) {
    fun toQueryOptions(): QueryOptions = QueryOptions(
        mode = inputMode,
        protectLevel1 = protectLevel1ShortCode,
        protectLevel2 = protectLevel2ShortCode,
        autoCommit4Code = autoCommit4Code,
        pushCommit5Code = pushCommit5Code,
        showWubiReverseHint = showWubiReverseHint,
        pureWubiZReversePinyin = pureWubiZReversePinyin,
        fuzzyInitials = fuzzyInitials,
        fuzzyFinals = fuzzyFinals,
        emojiSuggestEnabled = emojiSuggestEnabled,
        traditionalMode = traditionalMode
    )

    fun toWhitelistConfig(): WhitelistConfig = WhitelistConfig(
        apihzEnabled = apihzEnabled,
        apihzChannel = apihzChannel,
        chineseBqbEnabled = chineseBqbEnabled,
        chineseBqbProxyPrefix = chineseBqbProxyPrefix,
        customSourceEnabled = customSourceEnabled,
        customSourceUrl = customSourceUrl,
        extraImageHosts = extraImageHosts
            .split(',', ';', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet(),
        allowHttpForCustomHost = allowHttpForCustomHost
    )
}

/**
 * 本地偏好设置管理（键盘外观、手势、更新检查频率与 MIUI 适配参数，无任何敏感密钥）。
 */
class ImePreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): ImeConfig = ImeConfig(
        heightScalePercent = prefs.getInt(KEY_HEIGHT_SCALE, 100).coerceIn(80, 130),
        bottomPaddingExtraDp = prefs.getInt(KEY_BOTTOM_EXTRA_DP, 8).coerceIn(0, 48),
        hapticEnabled = prefs.getBoolean(KEY_HAPTIC_ENABLED, true),
        systemHapticMode = prefs.getBoolean(KEY_SYSTEM_HAPTIC, false),
        hapticDurationMs = prefs.getInt(KEY_HAPTIC_MS, 12).coerceIn(5, 30),
        swipeUpThresholdDp = prefs.getInt(KEY_SWIPE_THRESHOLD_DP, 22).coerceIn(14, 40),
        showSwipeHints = prefs.getBoolean(KEY_SHOW_SWIPE_HINTS, true),
        uppercaseKeycaps = prefs.getBoolean(KEY_UPPERCASE_KEYCAPS, true),
        showKeyPopup = prefs.getBoolean(KEY_SHOW_KEY_POPUP, true),
        autoPairChinesePunct = prefs.getBoolean(KEY_AUTO_PAIR_PUNCT, false),
        oneHandMode = OneHandMode.fromValue(prefs.getInt(KEY_ONE_HAND_MODE, OneHandMode.OFF.value)),
        chineseMode = prefs.getBoolean(KEY_CHINESE_MODE, true),
        traditionalMode = prefs.getBoolean(KEY_TRADITIONAL_MODE, false),
        inputMode = InputMode.fromValue(prefs.getInt(KEY_INPUT_MODE, InputMode.MIXED.value)),
        protectLevel1ShortCode = prefs.getBoolean(KEY_PROTECT_L1, true),
        protectLevel2ShortCode = prefs.getBoolean(KEY_PROTECT_L2, false),
        autoCommit4Code = prefs.getBoolean(KEY_AUTO_COMMIT_4, true),
        pushCommit5Code = prefs.getBoolean(KEY_PUSH_COMMIT_5, true),
        showWubiReverseHint = prefs.getBoolean(KEY_SHOW_WUBI_HINT, true),
        pureWubiZReversePinyin = prefs.getBoolean(KEY_PURE_WUBI_Z_REVERSE, false),
        fuzzyInitials = prefs.getBoolean(KEY_FUZZY_INITIALS, false),
        fuzzyFinals = prefs.getBoolean(KEY_FUZZY_FINALS, false),
        emojiSuggestEnabled = prefs.getBoolean(KEY_EMOJI_SUGGEST, true),
        nextWordPredictionEnabled = prefs.getBoolean(KEY_NEXT_WORD_PRED, true),
        keyboardThemePreset = KeyboardThemePreset.fromValue(prefs.getInt(KEY_THEME_PRESET, KeyboardThemePreset.DEFAULT.value)),
        swipeSymbolMap = SwipeSymbolMap.deserialize(prefs.getString(KEY_SWIPE_OVERRIDES, null)),
        apihzEnabled = prefs.getBoolean(KEY_APIHZ_ENABLED, false),
        apihzChannel = prefs.getString(KEY_APIHZ_CHANNEL, "official") ?: "official",
        chineseBqbEnabled = prefs.getBoolean(KEY_CHINESEBQB_ENABLED, true),
        chineseBqbProxyPrefix = prefs.getString(KEY_CHINESEBQB_PROXY, "") ?: "",
        customSourceEnabled = prefs.getBoolean(KEY_CUSTOM_SOURCE_ENABLED, false),
        customSourceUrl = prefs.getString(KEY_CUSTOM_SOURCE_URL, "") ?: "",
        customSourceJsonPath = prefs.getString(KEY_CUSTOM_SOURCE_PATH, "res") ?: "res",
        extraImageHosts = prefs.getString(KEY_EXTRA_IMAGE_HOSTS, "") ?: "",
        allowHttpForCustomHost = prefs.getBoolean(KEY_ALLOW_HTTP_CUSTOM, false),
        githubSyncRepo = prefs.getString(KEY_GITHUB_SYNC_REPO, "hwebuse/shurufa_data")?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "hwebuse/shurufa_data",
        updateCheckIntervalDays = normalizeIntervalDays(prefs.getInt(KEY_UPDATE_INTERVAL_DAYS, 0)),
        lastUpdateCheckTs = prefs.getLong(KEY_LAST_UPDATE_CHECK_TS, 0L),
        lastUpdateCheckFailedTs = prefs.getLong(KEY_LAST_UPDATE_FAIL_TS, 0L),
        updateCheckEtag = prefs.getString(KEY_UPDATE_ETAG, "") ?: "",
        skippedUpdateTag = prefs.getString(KEY_SKIPPED_UPDATE_TAG, "") ?: ""
    )

    fun setHeightScalePercent(value: Int) =
        prefs.edit().putInt(KEY_HEIGHT_SCALE, value.coerceIn(80, 130)).apply()

    fun setBottomPaddingExtraDp(value: Int) =
        prefs.edit().putInt(KEY_BOTTOM_EXTRA_DP, value.coerceIn(0, 48)).apply()

    fun setHapticEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_HAPTIC_ENABLED, value).apply()

    fun setSystemHapticMode(value: Boolean) =
        prefs.edit().putBoolean(KEY_SYSTEM_HAPTIC, value).apply()

    fun setHapticDurationMs(value: Int) =
        prefs.edit().putInt(KEY_HAPTIC_MS, value.coerceIn(5, 30)).apply()

    fun setSwipeUpThresholdDp(value: Int) =
        prefs.edit().putInt(KEY_SWIPE_THRESHOLD_DP, value.coerceIn(14, 40)).apply()

    fun setShowSwipeHints(value: Boolean) =
        prefs.edit().putBoolean(KEY_SHOW_SWIPE_HINTS, value).apply()

    fun setUppercaseKeycaps(value: Boolean) =
        prefs.edit().putBoolean(KEY_UPPERCASE_KEYCAPS, value).apply()

    fun setShowKeyPopup(value: Boolean) =
        prefs.edit().putBoolean(KEY_SHOW_KEY_POPUP, value).apply()

    fun setAutoPairChinesePunct(value: Boolean) =
        prefs.edit().putBoolean(KEY_AUTO_PAIR_PUNCT, value).apply()

    fun setOneHandMode(mode: OneHandMode) =
        prefs.edit().putInt(KEY_ONE_HAND_MODE, mode.value).apply()

    fun setChineseMode(value: Boolean) =
        prefs.edit().putBoolean(KEY_CHINESE_MODE, value).apply()

    fun setTraditionalMode(value: Boolean) =
        prefs.edit().putBoolean(KEY_TRADITIONAL_MODE, value).apply()

    fun setInputMode(mode: InputMode) =
        prefs.edit().putInt(KEY_INPUT_MODE, mode.value).apply()

    fun setProtectLevel1ShortCode(value: Boolean) =
        prefs.edit().putBoolean(KEY_PROTECT_L1, value).apply()

    fun setProtectLevel2ShortCode(value: Boolean) =
        prefs.edit().putBoolean(KEY_PROTECT_L2, value).apply()

    fun setAutoCommit4Code(value: Boolean) =
        prefs.edit().putBoolean(KEY_AUTO_COMMIT_4, value).apply()

    fun setPushCommit5Code(value: Boolean) =
        prefs.edit().putBoolean(KEY_PUSH_COMMIT_5, value).apply()

    fun setShowWubiReverseHint(value: Boolean) =
        prefs.edit().putBoolean(KEY_SHOW_WUBI_HINT, value).apply()

    fun setPureWubiZReversePinyin(value: Boolean) =
        prefs.edit().putBoolean(KEY_PURE_WUBI_Z_REVERSE, value).apply()

    fun setFuzzyInitials(value: Boolean) =
        prefs.edit().putBoolean(KEY_FUZZY_INITIALS, value).apply()

    fun setFuzzyFinals(value: Boolean) =
        prefs.edit().putBoolean(KEY_FUZZY_FINALS, value).apply()

    fun setEmojiSuggestEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_EMOJI_SUGGEST, value).apply()

    fun setNextWordPredictionEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_NEXT_WORD_PRED, value).apply()

    fun setKeyboardThemePreset(preset: KeyboardThemePreset) =
        prefs.edit().putInt(KEY_THEME_PRESET, preset.value).apply()

    fun setSwipeSymbolOverridesRaw(serialized: String?) {
        if (serialized.isNullOrBlank()) {
            prefs.edit().remove(KEY_SWIPE_OVERRIDES).apply()
        } else {
            prefs.edit().putString(KEY_SWIPE_OVERRIDES, serialized).apply()
        }
    }

    fun setApihzEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_APIHZ_ENABLED, value).apply()

    fun setApihzChannel(value: String) =
        prefs.edit().putString(KEY_APIHZ_CHANNEL, value).apply()

    fun setChineseBqbEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_CHINESEBQB_ENABLED, value).apply()

    fun setChineseBqbProxyPrefix(value: String) =
        prefs.edit().putString(KEY_CHINESEBQB_PROXY, value.trim()).apply()

    fun setCustomSourceEnabled(value: Boolean) =
        prefs.edit().putBoolean(KEY_CUSTOM_SOURCE_ENABLED, value).apply()

    fun setCustomSourceUrl(value: String) =
        prefs.edit().putString(KEY_CUSTOM_SOURCE_URL, value.trim()).apply()

    fun setCustomSourceJsonPath(value: String) =
        prefs.edit().putString(KEY_CUSTOM_SOURCE_PATH, value.trim()).apply()

    fun setExtraImageHosts(value: String) =
        prefs.edit().putString(KEY_EXTRA_IMAGE_HOSTS, value.trim()).apply()

    fun setAllowHttpForCustomHost(value: Boolean) =
        prefs.edit().putBoolean(KEY_ALLOW_HTTP_CUSTOM, value).apply()

    fun setGithubSyncRepo(value: String) =
        prefs.edit().putString(KEY_GITHUB_SYNC_REPO, value.trim()).apply()

    fun setUpdateCheckIntervalDays(days: Int) =
        prefs.edit().putInt(KEY_UPDATE_INTERVAL_DAYS, normalizeIntervalDays(days)).apply()

    fun setLastUpdateCheckTs(ts: Long) =
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_TS, ts).apply()

    fun setLastUpdateCheckFailedTs(ts: Long) =
        prefs.edit().putLong(KEY_LAST_UPDATE_FAIL_TS, ts).apply()

    fun setUpdateCheckEtag(etag: String) =
        prefs.edit().putString(KEY_UPDATE_ETAG, etag.trim()).apply()

    fun setSkippedUpdateTag(tag: String) =
        prefs.edit().putString(KEY_SKIPPED_UPDATE_TAG, tag.trim()).apply()

    fun saveCachedRelease(tag: String, notes: String, apkName: String, apkUrl: String, apkSizeBytes: Long, sha256: String?) {
        prefs.edit()
            .putString(KEY_CACHED_REL_TAG, tag)
            .putString(KEY_CACHED_REL_NOTES, notes)
            .putString(KEY_CACHED_REL_APK_NAME, apkName)
            .putString(KEY_CACHED_REL_APK_URL, apkUrl)
            .putLong(KEY_CACHED_REL_APK_SIZE, apkSizeBytes)
            .putString(KEY_CACHED_REL_SHA256, sha256.orEmpty())
            .apply()
    }

    fun loadCachedReleaseRaw(): CachedReleaseRaw? {
        val tag = prefs.getString(KEY_CACHED_REL_TAG, null)?.takeIf { it.isNotEmpty() } ?: return null
        val url = prefs.getString(KEY_CACHED_REL_APK_URL, null)?.takeIf { it.isNotEmpty() } ?: return null
        return CachedReleaseRaw(
            tagName = tag,
            notes = prefs.getString(KEY_CACHED_REL_NOTES, "无更新说明") ?: "无更新说明",
            apkName = prefs.getString(KEY_CACHED_REL_APK_NAME, "") ?: "",
            apkUrl = url,
            apkSizeBytes = prefs.getLong(KEY_CACHED_REL_APK_SIZE, 0L),
            expectedSha256 = prefs.getString(KEY_CACHED_REL_SHA256, null)?.takeIf { it.isNotEmpty() }
        )
    }

    data class CachedReleaseRaw(
        val tagName: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val expectedSha256: String?
    )

    private fun normalizeIntervalDays(days: Int): Int = when (days) {
        1, 7, 30 -> days
        else -> 0
    }

    fun setSwipeSymbolOverride(key: Char, symbol: String) {
        val updated = load().swipeSymbolMap.withOverride(key, symbol)
        prefs.edit().putString(KEY_SWIPE_OVERRIDES, updated.serializeOverrides()).apply()
    }

    fun resetSwipeSymbols() {
        prefs.edit().remove(KEY_SWIPE_OVERRIDES).apply()
    }

    fun getRecentEmojis(): List<String> {
        val raw = prefs.getString(KEY_RECENT_EMOJIS, null) ?: return emptyList()
        return raw.split(EMOJI_SEP).filter { it.isNotEmpty() }
    }

    fun recordRecentEmoji(emoji: String) {
        if (emoji.isEmpty()) return
        val next = ArrayList<String>(24)
        next.add(emoji)
        for (item in getRecentEmojis()) {
            if (item != emoji && next.size < 24) {
                next.add(item)
            }
        }
        prefs.edit().putString(KEY_RECENT_EMOJIS, next.joinToString(EMOJI_SEP)).apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS_NAME = "shurufa_prefs"
        private const val KEY_HEIGHT_SCALE = "height_scale_percent"
        private const val KEY_BOTTOM_EXTRA_DP = "bottom_padding_extra_dp"
        private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
        private const val KEY_SYSTEM_HAPTIC = "system_haptic_mode"
        private const val KEY_HAPTIC_MS = "haptic_duration_ms"
        private const val KEY_SWIPE_THRESHOLD_DP = "swipe_up_threshold_dp"
        private const val KEY_SHOW_SWIPE_HINTS = "show_swipe_hints"
        private const val KEY_UPPERCASE_KEYCAPS = "uppercase_keycaps"
        private const val KEY_SHOW_KEY_POPUP = "show_key_popup"
        private const val KEY_AUTO_PAIR_PUNCT = "auto_pair_chinese_punct"
        private const val KEY_ONE_HAND_MODE = "one_hand_mode"
        private const val KEY_CHINESE_MODE = "chinese_mode"
        private const val KEY_TRADITIONAL_MODE = "traditional_mode"
        private const val KEY_INPUT_MODE = "input_mode"
        private const val KEY_PROTECT_L1 = "protect_level1_short_code"
        private const val KEY_PROTECT_L2 = "protect_level2_short_code"
        private const val KEY_AUTO_COMMIT_4 = "auto_commit_4_code"
        private const val KEY_PUSH_COMMIT_5 = "push_commit_5_code"
        private const val KEY_SHOW_WUBI_HINT = "show_wubi_reverse_hint"
        private const val KEY_PURE_WUBI_Z_REVERSE = "pure_wubi_z_reverse_pinyin"
        private const val KEY_FUZZY_INITIALS = "fuzzy_initials"
        private const val KEY_FUZZY_FINALS = "fuzzy_finals"
        private const val KEY_EMOJI_SUGGEST = "emoji_suggest_enabled"
        private const val KEY_NEXT_WORD_PRED = "next_word_prediction_enabled"
        private const val KEY_THEME_PRESET = "keyboard_theme_preset"
        private const val KEY_SWIPE_OVERRIDES = "swipe_symbol_overrides"
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val EMOJI_SEP = "\u001F"
        private const val KEY_APIHZ_ENABLED = "media_apihz_enabled"
        private const val KEY_APIHZ_CHANNEL = "media_apihz_channel"
        private const val KEY_CHINESEBQB_ENABLED = "media_chinesebqb_enabled"
        private const val KEY_CHINESEBQB_PROXY = "media_chinesebqb_proxy"
        private const val KEY_CUSTOM_SOURCE_ENABLED = "media_custom_enabled"
        private const val KEY_CUSTOM_SOURCE_URL = "media_custom_url"
        private const val KEY_CUSTOM_SOURCE_PATH = "media_custom_json_path"
        private const val KEY_EXTRA_IMAGE_HOSTS = "media_extra_hosts"
        private const val KEY_ALLOW_HTTP_CUSTOM = "media_allow_http_custom"
        private const val KEY_GITHUB_SYNC_REPO = "github_sync_repo"
        private const val KEY_UPDATE_INTERVAL_DAYS = "update_check_interval_days"
        private const val KEY_LAST_UPDATE_CHECK_TS = "last_update_check_ts"
        private const val KEY_LAST_UPDATE_FAIL_TS = "last_update_check_fail_ts"
        private const val KEY_UPDATE_ETAG = "update_check_etag"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val KEY_CACHED_REL_TAG = "cached_rel_tag"
        private const val KEY_CACHED_REL_NOTES = "cached_rel_notes"
        private const val KEY_CACHED_REL_APK_NAME = "cached_rel_apk_name"
        private const val KEY_CACHED_REL_APK_URL = "cached_rel_apk_url"
        private const val KEY_CACHED_REL_APK_SIZE = "cached_rel_apk_size"
        private const val KEY_CACHED_REL_SHA256 = "cached_rel_sha256"
    }
}
