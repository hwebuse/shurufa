package io.github.hwebuse.shurufa.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainWhitelistTest {

    @Test
    fun coreGithubHosts_allowedOverHttpsOnly() {
        val cfg = WhitelistConfig(apihzEnabled = false, chineseBqbEnabled = false)
        assertTrue(DomainWhitelist.isAllowed("api.github.com", true, cfg))
        assertTrue(DomainWhitelist.isAllowed("github.com", true, cfg))
        assertTrue(DomainWhitelist.isAllowed("objects.githubusercontent.com", true, cfg))
        assertTrue(DomainWhitelist.isAllowed("release-assets.githubusercontent.com", true, cfg))
        assertFalse(DomainWhitelist.isAllowed("api.github.com", false, cfg))
        assertFalse(DomainWhitelist.isAllowed("evil-github.com", true, cfg))
        assertFalse(DomainWhitelist.isAllowed("tenor.googleapis.com", true, cfg))
    }

    @Test
    fun apihzHosts_onlyAllowedWhenEnabledAndChannelMatched() {
        val off = WhitelistConfig(apihzEnabled = false, chineseBqbEnabled = false)
        assertFalse(DomainWhitelist.isAllowed("cn.apihz.cn", true, off))

        val baidu = WhitelistConfig(apihzEnabled = true, apihzChannel = "baidu", chineseBqbEnabled = false)
        assertTrue(DomainWhitelist.isAllowed("cn.apihz.cn", true, baidu))
        assertTrue(DomainWhitelist.isAllowed("res.apihz.cn", true, baidu))
        assertTrue(DomainWhitelist.isAllowed("img1.baidu.com", true, baidu))
        assertFalse(DomainWhitelist.isAllowed("evilbaidu.com", true, baidu))
        assertFalse(DomainWhitelist.isAllowed("img.sogoucdn.com", true, baidu))
    }

    @Test
    fun customHostAndProxy_respectedSafely() {
        val cfg = WhitelistConfig(
            chineseBqbEnabled = true,
            chineseBqbProxyPrefix = "https://ghproxy.net",
            customSourceEnabled = true,
            customSourceUrl = "https://stickers.example.org/search?q={query}",
            allowHttpForCustomHost = false
        )
        assertTrue(DomainWhitelist.isAllowed("ghproxy.net", true, cfg))
        assertTrue(DomainWhitelist.isAllowed("stickers.example.org", true, cfg))
        assertFalse(DomainWhitelist.isAllowed("stickers.example.org", false, cfg))
    }

    @Test
    fun redactSensitiveUrl_masksApiKeysAndTokens() {
        val url = "https://cn.apihz.cn/api/img/apihzbqb.php?id=123456&key=SECRET_ABC&words=happy"
        val redacted = DomainWhitelist.redactSensitiveUrl(url)
        assertFalse(redacted.contains("123456"))
        assertFalse(redacted.contains("SECRET_ABC"))
        assertTrue(redacted.contains("words=happy"))
        assertEquals(
            "https://cn.apihz.cn/api/img/apihzbqb.php?id=***&key=***&words=happy",
            redacted
        )
    }
}
