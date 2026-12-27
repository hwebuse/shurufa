package io.github.hwebuse.shurufa.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class UpdateCheckPolicyTest {

    private val day = UpdateCheckPolicy.DAY_MS

    @Test
    fun intervalAndBackoffWorkAsExpected() {
        val now = 1_000_000_000L
        assertFalse(UpdateCheckPolicy.shouldCheckNow(0, 0L, 0L, now))
        assertTrue(UpdateCheckPolicy.shouldCheckNow(7, 0L, 0L, now))
        assertFalse(UpdateCheckPolicy.shouldCheckNow(7, now - 6 * day, 0L, now))
        assertTrue(UpdateCheckPolicy.shouldCheckNow(7, now - 7 * day, 0L, now))
        assertFalse(UpdateCheckPolicy.shouldCheckNow(7, now - 8 * day, now - 60_000L, now))
        assertTrue(UpdateCheckPolicy.shouldCheckNow(7, now - 8 * day, now - UpdateCheckPolicy.FAILURE_BACKOFF_MS, now))
    }

    @Test
    fun skipTagSuppressesOnlyMatchingRelease() {
        assertTrue(UpdateCheckPolicy.shouldNotify("v1.5.0", "1.4.0", ""))
        assertFalse(UpdateCheckPolicy.shouldNotify("v1.5.0", "1.4.0", "v1.5.0"))
        assertTrue(UpdateCheckPolicy.shouldNotify("v1.5.1", "1.4.0", "v1.5.0"))
        assertFalse(UpdateCheckPolicy.shouldNotify("v1.4.0", "1.4.0", ""))
    }

    @Test
    fun friendlyErrorsMentionTimeoutAndNetwork() {
        assertTrue(UpdateCheckPolicy.friendlyNetworkError(SocketTimeoutException(), "检查更新失败").contains("超时"))
        assertTrue(UpdateCheckPolicy.friendlyNetworkError(UnknownHostException(), "上传失败").contains("网络"))
    }
}
