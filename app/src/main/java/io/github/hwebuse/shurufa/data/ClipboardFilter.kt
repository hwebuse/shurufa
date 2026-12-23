package io.github.hwebuse.shurufa.data

/**
 * 剪贴板敏感标记与记录规则（纯 Kotlin，零 Android 运行时依赖，便于单元测试）。
 */
object ClipboardFilter {

    // API 33 正式常量 ClipDescription.EXTRA_IS_SENSITIVE 的键值；API 31/32 密码管理器亦使用该键
    const val EXTRA_IS_SENSITIVE_KEY = "android.content.extra.IS_SENSITIVE"
    const val MAX_NORMAL_RECORDS = 20
    const val MAX_ENTRY_LENGTH = 8_000

    fun isSensitiveFlag(apiSensitiveBoolean: Boolean?, rawExtraBoolean: Boolean?): Boolean =
        apiSensitiveBoolean == true || rawExtraBoolean == true

    fun shouldRecord(
        text: String?,
        isPasswordField: Boolean,
        isSensitive: Boolean
    ): Boolean {
        if (isPasswordField || isSensitive) return false
        if (text.isNullOrBlank()) return false
        return true
    }

    fun normalizeForStorage(text: String): String =
        if (text.length > MAX_ENTRY_LENGTH) text.substring(0, MAX_ENTRY_LENGTH) else text
}
