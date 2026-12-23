package io.github.hwebuse.shurufa.media

data class MediaItem(
    val url: String,
    val title: String,
    val sourceId: String,
    val isGifHint: Boolean = url.lowercase().contains(".gif"),
    val thumbUrl: String? = null
)

sealed class MediaResult {
    data class Success(val items: List<MediaItem>, val notice: String? = null) : MediaResult()
    data class Error(val message: String) : MediaResult()
}

interface MediaSearchProvider {
    val id: String
    val displayName: String
    suspend fun search(keyword: String, page: Int = 1): MediaResult
}

/**
 * 滑动时间窗节流器（纯 Kotlin，用于控制 apihz.cn 免费额度 10 次/分钟）。
 */
class SlidingWindowRateLimiter(
    private val maxPerWindow: Int = 10,
    private val windowMs: Long = 60_000L
) {
    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(nowMs: Long = System.currentTimeMillis()): Boolean {
        while (timestamps.isNotEmpty() && nowMs - timestamps.first() >= windowMs) {
            timestamps.removeFirst()
        }
        if (timestamps.size >= maxPerWindow) return false
        timestamps.addLast(nowMs)
        return true
    }

    @Synchronized
    fun remainingWaitSeconds(nowMs: Long = System.currentTimeMillis()): Int {
        while (timestamps.isNotEmpty() && nowMs - timestamps.first() >= windowMs) {
            timestamps.removeFirst()
        }
        if (timestamps.size < maxPerWindow) return 0
        val oldest = timestamps.first()
        return ((windowMs - (nowMs - oldest)) / 1000L).toInt().coerceAtLeast(1)
    }
}
