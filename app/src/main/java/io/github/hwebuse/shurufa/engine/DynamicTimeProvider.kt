package io.github.hwebuse.shurufa.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 纯离线动态日期 / 时间 / 星期候选生成器（零 Android 依赖，便于单元测试）。
 *
 * 触发原则：
 * - 拼音 / 混输模式：支持 rq/riqi、sj/shijian、xq/xingqi、jt/jintian、mt/mingtian、zt/zuotian；
 * - 五笔 / 混输模式：支持 86 五笔 4 码 jjad(日期)、jfuj(时间)、jtad(星期)、wygd(今天)、jegd(明天)、jtgd(昨天)；
 * - 纯五笔模式绝不劫持 rq(换)、sj(查)、xq(约) 等 2 码简码。
 */
object DynamicTimeProvider {

    data class TimeCandidate(
        val value: String,
        val label: String
    )

    private val DATE_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val DATE_CN = DateTimeFormatter.ofPattern("yyyy年M月d日")
    private val DATE_SLASH = DateTimeFormatter.ofPattern("yyyy/MM/dd")
    private val TIME_HM = DateTimeFormatter.ofPattern("HH:mm")
    private val TIME_HMS = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val DATE_TIME_HM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private val PINYIN_TRIGGERS = mapOf(
        "rq" to Kind.DATE,
        "riqi" to Kind.DATE,
        "sj" to Kind.TIME,
        "shijian" to Kind.TIME,
        "xq" to Kind.WEEKDAY,
        "xingqi" to Kind.WEEKDAY,
        "jt" to Kind.TODAY,
        "jintian" to Kind.TODAY,
        "mt" to Kind.TOMORROW,
        "mingtian" to Kind.TOMORROW,
        "zt" to Kind.YESTERDAY,
        "zuotian" to Kind.YESTERDAY
    )

    private val WUBI_TRIGGERS = mapOf(
        "jjad" to Kind.DATE,
        "jfuj" to Kind.TIME,
        "jtad" to Kind.WEEKDAY,
        "wygd" to Kind.TODAY,
        "jegd" to Kind.TOMORROW,
        "jtgd" to Kind.YESTERDAY
    )

    private enum class Kind {
        DATE, TIME, WEEKDAY, TODAY, TOMORROW, YESTERDAY
    }

    fun candidatesFor(
        rawCode: String,
        mode: InputMode,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<TimeCandidate> {
        val code = rawCode.lowercase()
        val kind = resolveKind(code, mode) ?: return emptyList()
        val now = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        return when (kind) {
            Kind.DATE -> listOf(
                TimeCandidate(now.format(DATE_ISO), "日期"),
                TimeCandidate(now.format(DATE_CN), "日期"),
                TimeCandidate(now.format(DATE_SLASH), "日期")
            )
            Kind.TIME -> listOf(
                TimeCandidate(now.format(TIME_HM), "时间"),
                TimeCandidate(now.format(TIME_HMS), "时间"),
                TimeCandidate(now.format(DATE_TIME_HM), "时间")
            )
            Kind.WEEKDAY -> {
                val wk = weekdayChar(now.dayOfWeek)
                listOf(
                    TimeCandidate("星期$wk", "星期"),
                    TimeCandidate("周$wk", "星期")
                )
            }
            Kind.TODAY -> dayCandidates(now, "今天")
            Kind.TOMORROW -> dayCandidates(now.plusDays(1), "明天")
            Kind.YESTERDAY -> dayCandidates(now.minusDays(1), "昨天")
        }
    }

    fun isWubiTimeTrigger(rawCode: String): Boolean =
        rawCode.lowercase() in WUBI_TRIGGERS

    private fun resolveKind(lowerCode: String, mode: InputMode): Kind? = when (mode) {
        InputMode.WUBI -> WUBI_TRIGGERS[lowerCode]
        InputMode.PINYIN -> PINYIN_TRIGGERS[lowerCode]
        InputMode.MIXED -> WUBI_TRIGGERS[lowerCode] ?: PINYIN_TRIGGERS[lowerCode]
    }

    private fun dayCandidates(dt: java.time.ZonedDateTime, label: String): List<TimeCandidate> {
        val wk = weekdayChar(dt.dayOfWeek)
        return listOf(
            TimeCandidate(dt.format(DATE_ISO), label),
            TimeCandidate(dt.format(DATE_CN), label),
            TimeCandidate("星期$wk", label)
        )
    }

    private fun weekdayChar(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }
}
