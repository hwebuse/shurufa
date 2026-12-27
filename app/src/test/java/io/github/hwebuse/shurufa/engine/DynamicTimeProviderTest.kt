package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DynamicTimeProviderTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    // 2026-12-27 23:15:28（星期日）
    private val fixedMs = ZonedDateTime.of(2026, 12, 27, 23, 15, 28, 0, zone).toInstant().toEpochMilli()

    @Test
    fun pinyinAndMixedTriggersProduceFormattedDatesAndTimes() {
        val datePy = DynamicTimeProvider.candidatesFor("rq", InputMode.PINYIN, fixedMs, zone)
        assertEquals(listOf("2026-12-27", "2026年12月27日", "2026/12/27"), datePy.map { it.value })

        val timePy = DynamicTimeProvider.candidatesFor("shijian", InputMode.PINYIN, fixedMs, zone)
        assertEquals(listOf("23:15", "23:15:28", "2026-12-27 23:15"), timePy.map { it.value })

        val weekMix = DynamicTimeProvider.candidatesFor("xq", InputMode.MIXED, fixedMs, zone)
        assertEquals(listOf("星期日", "周日"), weekMix.map { it.value })

        val tomorrow = DynamicTimeProvider.candidatesFor("mingtian", InputMode.MIXED, fixedMs, zone)
        assertEquals(listOf("2026-12-28", "2026年12月28日", "星期一"), tomorrow.map { it.value })

        val yesterday = DynamicTimeProvider.candidatesFor("zt", InputMode.PINYIN, fixedMs, zone)
        assertEquals(listOf("2026-12-26", "2026年12月26日", "星期六"), yesterday.map { it.value })
    }

    @Test
    fun wubiTriggersMatchFourCodeWordsWithoutHijackingTwoCodeShortCodes() {
        assertTrue(DynamicTimeProvider.candidatesFor("rq", InputMode.WUBI, fixedMs, zone).isEmpty())
        assertTrue(DynamicTimeProvider.candidatesFor("sj", InputMode.WUBI, fixedMs, zone).isEmpty())
        assertTrue(DynamicTimeProvider.candidatesFor("xq", InputMode.WUBI, fixedMs, zone).isEmpty())

        assertEquals(
            listOf("2026-12-27", "2026年12月27日", "2026/12/27"),
            DynamicTimeProvider.candidatesFor("jjad", InputMode.WUBI, fixedMs, zone).map { it.value }
        )
        assertEquals(
            listOf("23:15", "23:15:28", "2026-12-27 23:15"),
            DynamicTimeProvider.candidatesFor("jfuj", InputMode.WUBI, fixedMs, zone).map { it.value }
        )
        assertEquals(
            listOf("星期日", "周日"),
            DynamicTimeProvider.candidatesFor("jtad", InputMode.MIXED, fixedMs, zone).map { it.value }
        )
        assertEquals("2026-12-27", DynamicTimeProvider.candidatesFor("wygd", InputMode.WUBI, fixedMs, zone).first().value)
        assertEquals("2026-12-28", DynamicTimeProvider.candidatesFor("jegd", InputMode.WUBI, fixedMs, zone).first().value)
        assertEquals("2026-12-26", DynamicTimeProvider.candidatesFor("jtgd", InputMode.WUBI, fixedMs, zone).first().value)
    }

    @Test
    fun rankerPlacesDynamicTimeAfterPrimaryCandidate() {
        val ranked = CandidateRanker.rank(
            rawCode = "jfuj",
            candidates = listOf(
                Candidate("时间", "时间", "jfuj", "wubi", baseWeight = 1000L, source = CandidateSource.WUBI_EXACT),
                Candidate("时坚", "时坚", "jfuj", "wubi", baseWeight = 100L, source = CandidateSource.WUBI_EXACT),
                Candidate("23:15", "23:15", "jfuj", "wubi", wubiHint = "时间", source = CandidateSource.DYNAMIC_TIME),
                Candidate("23:15:28", "23:15:28", "jfuj", "wubi", wubiHint = "时间", source = CandidateSource.DYNAMIC_TIME)
            ),
            options = QueryOptions(mode = InputMode.WUBI)
        )
        assertEquals(listOf("时间", "23:15", "23:15:28", "时坚"), ranked.map { it.word })
    }
}
