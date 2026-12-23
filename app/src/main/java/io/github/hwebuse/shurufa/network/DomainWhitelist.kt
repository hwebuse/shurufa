package io.github.hwebuse.shurufa.network

import java.net.URI

/**
 * 网络请求域名白名单与 URL 脱敏规则（纯 Kotlin，零 Android 依赖，便于单元测试）。
 *
 * 严格遵循 SPEC.md 第 1 / 5.2 / 6.2 节：
 * - 基础放行：api.github.com 与 GitHub Releases 重定向下载域名
 * - 图源放行：仅在用户显式启用对应图源时加入白名单
 * - 审计日志自动脱敏 key / id / token 等敏感查询参数
 */
data class WhitelistConfig(
    val apihzEnabled: Boolean = false,
    val apihzChannel: String = "official", // official | baidu | sogou
    val chineseBqbEnabled: Boolean = true,
    val chineseBqbProxyPrefix: String = "",
    val customSourceEnabled: Boolean = false,
    val customSourceUrl: String = "",
    val extraImageHosts: Set<String> = emptySet(),
    val allowHttpForCustomHost: Boolean = false
)

object DomainWhitelist {

    private val CORE_GITHUB_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private val APIHZ_BASE_HOSTS = setOf("cn.apihz.cn", "res.apihz.cn")
    private val APIHZ_BAIDU_IMAGE_SUFFIXES = setOf(".baidu.com", ".bdstatic.com", ".bdimg.com")
    private val APIHZ_SOGOU_IMAGE_SUFFIXES = setOf(".sogoucdn.com", ".sogou.com", ".gtimg.cn", ".qq.com", ".qpic.cn")

    private val CHINESEBQB_HOSTS = setOf(
        "zhaoolee.com",
        "raw.githubusercontent.com",
        "cdn.jsdelivr.net"
    )

    private val SENSITIVE_PARAM_REGEX =
        Regex("([?&](?:key|id|token|access_token|api_key|apikey|secret|sign)=)[^&]+", RegexOption.IGNORE_CASE)

    fun isAllowed(hostRaw: String, isHttps: Boolean, config: WhitelistConfig): Boolean {
        val host = hostRaw.trim().lowercase().trimEnd('.')
        if (host.isEmpty()) return false

        if (!isHttps) {
            // 仅允许用户显式授权的自定义源使用 http://（例如局域网私有图床）
            val customHost = extractHost(config.customSourceUrl)
            if (!(config.allowHttpForCustomHost && config.customSourceEnabled && customHost != null && host == customHost)) {
                return false
            }
        }

        if (host in CORE_GITHUB_HOSTS) return true

        if (config.chineseBqbEnabled) {
            if (host in CHINESEBQB_HOSTS) return true
            extractHost(config.chineseBqbProxyPrefix)?.let { if (host == it) return true }
        }

        if (config.apihzEnabled) {
            if (host in APIHZ_BASE_HOSTS) return true
            when (config.apihzChannel) {
                "baidu" -> {
                    if (APIHZ_BAIDU_IMAGE_SUFFIXES.any { matchesDomainOrSubdomain(host, it.removePrefix(".")) }) return true
                }
                "sogou" -> {
                    if (APIHZ_SOGOU_IMAGE_SUFFIXES.any { matchesDomainOrSubdomain(host, it.removePrefix(".")) }) return true
                }
            }
        }

        if (config.customSourceEnabled) {
            extractHost(config.customSourceUrl)?.let { if (host == it) return true }
        }

        for (extra in config.extraImageHosts) {
            val clean = extra.trim().lowercase().removePrefix("*.")
            if (clean.isNotEmpty() && matchesDomainOrSubdomain(host, clean)) return true
        }

        return false
    }

    /**
     * 防止 evil-github.com 冒充 github.com 的严格域名/子域名匹配。
     */
    fun matchesDomainOrSubdomain(host: String, domain: String): Boolean {
        val h = host.lowercase()
        val d = domain.lowercase()
        return h == d || h.endsWith(".$d")
    }

    fun extractHost(urlString: String?): String? {
        if (urlString.isNullOrBlank()) return null
        // 模板占位符 {query} / {page} 在 RFC 2396 URI 中属于非法字符，解析域名前先替换
        val sanitized = urlString.trim()
            .replace("{query}", "q")
            .replace("{page}", "1")
        return runCatching {
            URI(sanitized).host?.lowercase()?.trimEnd('.')
        }.getOrNull()
    }

    fun redactSensitiveUrl(url: String): String =
        SENSITIVE_PARAM_REGEX.replace(url) { m -> "${m.groupValues[1]}***" }
}
