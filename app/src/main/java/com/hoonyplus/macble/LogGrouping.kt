package com.hoonyplus.macble

/**
 * v0.3.3: 로그를 시간대·날짜·월 계층으로 묶는 순수 로직(Android 의존 없음 → JVM 단위 테스트 가능).
 *
 * - 시간대: `22시`, `21시`, … **최신 시간대 우선**. 로그가 없는 시간대는 만들지 않는다.
 * - 날짜: `2026-12-27`, `2026-12-26`, … **최신 날짜 우선**.
 * - 월: `2026-12` → 그 달의 날짜들(최신 우선).
 */
object LogGrouping {

    data class HourGroup(val hour: Int, val entries: List<LogEntry>) {
        /** `22시` */
        val label: String get() = "${hour}시"
        val count: Int get() = entries.size
    }

    data class DayGroup(val date: String, val entries: List<LogEntry>) {
        val count: Int get() = entries.size
    }

    data class MonthGroup(val month: String, val dates: List<String>) {
        val count: Int get() = dates.size
    }

    /** `HH:mm:ss` 의 시(0..23). 해석할 수 없으면 null. */
    fun hourOf(time: String): Int? {
        val hh = time.substringBefore(':').trim()
        return hh.toIntOrNull()?.takeIf { it in 0..23 }
    }

    fun hourOf(entry: LogEntry): Int? = hourOf(entry.time)

    /**
     * 시간대별 그룹 — 큰 시(최신) 우선. 로그가 없는 시간대는 결과에 없다(빈 시간대 숨김).
     * 같은 시간대 안의 로그는 원래 순서(입력된 시간순)를 유지한다.
     */
    fun groupByHour(entries: List<LogEntry>): List<HourGroup> =
        entries.groupBy { hourOf(it) ?: 0 }
            .toSortedMap(compareByDescending { it })
            .map { (hour, list) -> HourGroup(hour, list) }

    /**
     * 날짜별 그룹 — 날짜 내림차순(최신 우선). 날짜가 비어 있는(구형 `[HH:mm:ss]`) 라인은
     * [fallbackDate](보통 오늘)로 묶는다.
     */
    fun groupByDate(entries: List<LogEntry>, fallbackDate: String = ""): List<DayGroup> =
        entries.groupBy { it.date.ifEmpty { fallbackDate } }
            .toSortedMap(compareByDescending { it })
            .map { (date, list) -> DayGroup(date, list) }

    /**
     * 날짜 목록을 월별로 묶는다 — 월 내림차순, 각 월의 날짜도 내림차순.
     * `YYYY-MM-DD` 형식이 아닌 값은 무시한다.
     */
    fun groupDatesByMonth(dates: List<String>): List<MonthGroup> =
        dates.filter { DATE_REGEX.matches(it) }
            .groupBy { it.substring(0, 7) }
            .toSortedMap(compareByDescending { it })
            .map { (month, list) -> MonthGroup(month, list.sortedDescending().distinct()) }

    private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
}
