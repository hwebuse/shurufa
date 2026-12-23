package io.github.hwebuse.shurufa.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRateLimiterAndMimeTest {

    @Test
    fun slidingWindowRateLimiter_blocksAfterTenPerMinute() {
        val limiter = SlidingWindowRateLimiter(maxPerWindow = 10, windowMs = 60_000L)
        for (i in 0 until 10) {
            assertTrue("Call $i should succeed", limiter.tryAcquire(nowMs = 1_000L + i * 100L))
        }
        assertFalse(limiter.tryAcquire(nowMs = 5_000L))
        assertTrue(limiter.remainingWaitSeconds(nowMs = 5_000L) > 0)
        // 60 秒滑窗过后应恢复
        assertTrue(limiter.tryAcquire(nowMs = 61_500L))
    }

    @Test
    fun detectImageMime_identifiesGifPngJpegWebp() {
        val gif = byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte())
        assertEquals("image/gif" to "gif", MediaCommitter.detectImageMime(gif))

        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals("image/png" to "png", MediaCommitter.detectImageMime(png))

        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("image/jpeg" to "jpg", MediaCommitter.detectImageMime(jpg))

        val webp = "RIFF1234WEBP".toByteArray(Charsets.US_ASCII)
        assertEquals("image/webp" to "webp", MediaCommitter.detectImageMime(webp))

        assertNull(MediaCommitter.detectImageMime("hello".toByteArray()))
    }
}
