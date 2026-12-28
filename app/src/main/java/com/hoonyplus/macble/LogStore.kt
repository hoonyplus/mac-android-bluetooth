package com.hoonyplus.macble

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class LogEntry(
    val id: Long,
    val time: String,
    val source: String,
    val text: String,
    /** v0.3.3: 로그 날짜(`YYYY-MM-DD`). 비어 있으면 날짜 없는 구형 `[HH:mm:ss]` 라인. */
    val date: String = ""
)

/**
 * 앱 화면의 로그 목록과 저장소.
 *
 * - **날짜별 저장소 모드**(v0.3.3, [DailyPersistence] — `logs/YYYY-MM-DD.log` 하루 한 파일):
 *   [logs] 는 **오늘** 로그(하루 최대 [MAX_DAY_ENTRIES]줄)만 메모리에 두고, 과거 날짜 로그는
 *   [loadDay] 로 그때그때 파일에서 읽는다. 자정이 지나면 [add] 가 새 날짜로 넘어가고
 *   어제 로그는 [pastDates] 로 옮겨진다. [clearToday]/[clearDay]/[clearAll] 로 지운다.
 * - **구형 단일 파일 모드**([Persistence] 만 구현, 예전 `macble-log.txt`):
 *   최근 [MAX_ENTRIES]줄을 메모리에 두고 그대로 저장한다(기존 동작 유지).
 *
 * 토큰 같은 비밀값은 여기에 넣지 않는다.
 */
class LogStore(
    private val persistence: Persistence? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** 로그 영속화 백엔드. 구현은 IO 를 호출한 스레드 밖(백그라운드)에서 처리해야 한다. */
    interface Persistence {
        fun loadLines(): List<String>
        fun requestSave(lines: List<String>)
        fun flush() {}
    }

    /** v0.3.3: 날짜별 파일(`logs/YYYY-MM-DD.log`) 저장소. 구현은 [LogFilePersistence]. */
    interface DailyPersistence : Persistence {
        /** 해당 날짜 파일의 줄 목록(없으면 빈 목록). */
        fun loadDayLines(date: String): List<String>
        /** 로그가 있는 날짜 목록(정렬은 호출부에서 한다). */
        fun availableDates(): List<String>
        /** 해당 날짜 파일 저장 요청(비동기 가능). 하루 한도는 구현이 지킨다. */
        fun requestSaveDay(date: String, lines: List<String>)
        /** 해당 날짜 파일 삭제. */
        fun requestDeleteDay(date: String)
        /** 모든 날짜 파일 삭제. */
        fun requestDeleteAll()
    }

    private val counter = AtomicLong(0)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())

    /**
     * 화면에 보여 줄 메모리 로그. 날짜별 저장소 모드에서는 **오늘** 로그,
     * 구형 단일 파일 모드에서는 최근 [MAX_ENTRIES]줄 전체.
     */
    val logs = _logs.asStateFlow()

    private val _pastDates = MutableStateFlow<List<String>>(emptyList())

    /** 오늘 이전에 로그가 있는 날짜(최신 우선). 날짜별 저장소 모드에서만 채워진다. */
    val pastDates = _pastDates.asStateFlow()

    private val daily: DailyPersistence? = persistence as? DailyPersistence
    private var currentDate: String = ""
    private val knownPastDates = LinkedHashSet<String>()

    init {
        if (persistence != null) {
            try {
                if (daily != null) {
                    currentDate = formatDate(clock())
                    _logs.value = parseDay(currentDate, daily.loadDayLines(currentDate)).takeLast(MAX_DAY_ENTRIES)
                    refreshPastDates()
                } else {
                    for (line in persistence.loadLines().takeLast(MAX_ENTRIES)) {
                        val parsed = parseLine(line) ?: continue
                        _logs.update { it + parsed.copy(id = counter.incrementAndGet()) }
                    }
                }
            } catch (_: Throwable) {
                // 복원 실패는 무시하고 빈 로그로 시작한다.
            }
        }
    }

    fun add(source: String, text: String) {
        val now = clock()
        val time = synchronized(timeFormat) { timeFormat.format(Date(now)) }
        val d = daily
        if (d != null) {
            val date = formatDate(now)
            if (currentDate.isEmpty()) currentDate = date
            if (date != currentDate) rolloverTo(date)
            val entry = LogEntry(counter.incrementAndGet(), time, source, text, date)
            val updated = (_logs.value + entry).takeLast(MAX_DAY_ENTRIES)
            _logs.value = updated
            try {
                d.requestSaveDay(date, updated.map { formatLine(it) })
            } catch (_: Throwable) {
            }
            return
        }
        val entry = LogEntry(counter.incrementAndGet(), time, source, text)
        _logs.update { current -> (current + entry).takeLast(MAX_ENTRIES) }
        saveAsync()
    }

    /** 자정이 지나 날짜가 바뀌면 오늘 로그를 새 날짜 파일 기준으로 다시 시작한다(어제 로그는 과거로 이동). */
    private fun rolloverTo(newDate: String) {
        val prev = currentDate
        if (prev.isNotEmpty() && _logs.value.isNotEmpty()) knownPastDates += prev
        currentDate = newDate
        val d = daily ?: return
        _logs.value = try {
            parseDay(newDate, d.loadDayLines(newDate)).takeLast(MAX_DAY_ENTRIES)
        } catch (_: Throwable) {
            emptyList()
        }
        refreshPastDates()
    }

    /** 오늘 날짜(`YYYY-MM-DD`). */
    fun today(): String = currentDate.ifEmpty { formatDate(clock()) }

    /** 날짜별 모드에서 [date] 의 로그를 읽는다. 오늘은 메모리, 과거는 파일 IO — 백그라운드 스레드에서 호출. */
    fun loadDay(date: String): List<LogEntry> {
        val d = daily ?: return if (date == today()) _logs.value else emptyList()
        if (date == today()) return _logs.value
        return try {
            parseDay(date, d.loadDayLines(date))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 과거 날짜별 로그 줄 수. 파일 IO — 백그라운드 스레드에서 호출. */
    fun dayCounts(): Map<String, Int> {
        val d = daily ?: return emptyMap()
        return try {
            d.availableDates()
                .filter { it < today() }
                .associateWith { date -> d.loadDayLines(date).count { parseLine(it, date) != null } }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /** 오늘 로그를 지운다. 날짜별 모드에서는 오늘 파일도 삭제한다. */
    fun clearToday() {
        _logs.value = emptyList()
        val d = daily
        if (d != null) {
            try {
                d.requestDeleteDay(today())
            } catch (_: Throwable) {
            }
            refreshPastDates()
            return
        }
        saveAsync()
    }

    /** [date] 날짜의 로그를 지운다. 오늘이면 메모리도 비운다. */
    fun clearDay(date: String) {
        val d = daily ?: return
        if (date == today()) _logs.value = emptyList()
        try {
            d.requestDeleteDay(date)
        } catch (_: Throwable) {
        }
        knownPastDates -= date
        refreshPastDates()
    }

    /** 오늘·과거 모든 로그를 지운다(구형 단일 파일 포함). */
    fun clearAll() {
        _logs.value = emptyList()
        knownPastDates.clear()
        val d = daily
        if (d != null) {
            try {
                d.requestDeleteAll()
            } catch (_: Throwable) {
            }
            _pastDates.value = emptyList()
            return
        }
        saveAsync()
    }

    /** 과거 날짜 목록을 저장소·메모리 기준으로 다시 계산한다. */
    fun refreshPastDates() {
        val d = daily ?: return
        val today = today()
        _pastDates.value = try {
            (d.availableDates() + knownPastDates)
                .filter { it.length == 10 && it < today }
                .distinct()
                .sortedDescending()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 파일·크래시 리포트용 최근 로그 줄 목록 (비밀값 패턴은 가림). 날짜별 모드에서는 오늘 + 지난 날짜에서 최근 300줄. */
    fun snapshotLines(): List<String> {
        val d = daily
        if (d == null) return _logs.value.map { formatLine(it) }
        val todayLines = _logs.value.map { formatLine(it) }
        if (todayLines.size >= MAX_ENTRIES) return todayLines.takeLast(MAX_ENTRIES)
        return try {
            val older = ArrayList<String>()
            for (date in _pastDates.value) {
                if (older.size + todayLines.size >= MAX_ENTRIES) break
                val lines = d.loadDayLines(date).mapNotNull { line -> parseLine(line, date)?.let { formatLine(it) } }
                older.addAll(0, lines)
            }
            (older + todayLines).takeLast(MAX_ENTRIES)
        } catch (_: Throwable) {
            todayLines
        }
    }

    private fun saveAsync() {
        try {
            persistence?.requestSave(snapshotLines())
        } catch (_: Throwable) {
        }
    }

    private fun formatDate(millis: Long): String =
        synchronized(dateFormat) { dateFormat.format(Date(millis)) }

    private fun parseDay(date: String, lines: List<String>): List<LogEntry> =
        lines.mapNotNull { parseLine(it, date) }.map { it.copy(id = counter.incrementAndGet()) }

    companion object {
        /** 구형 단일 파일·크래시 리포트의 최근 줄 수. */
        const val MAX_ENTRIES = 300

        /** v0.3.3: 날짜별 파일 하루 최대 줄 수(안전 캡 — 넘으면 오래된 줄부터 버린다). */
        const val MAX_DAY_ENTRIES = 2000

        /** v0.3.3: 날짜별 파일 보관 일수(오늘 포함 최근 30일, 30일 초과 파일은 정리). */
        const val RETENTION_DAYS = 30

        /** v0.3.3: `[YYYY-MM-DD HH:mm:ss] source: text` */
        private val DATED_LINE_REGEX = Regex("^\\[(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2}:\\d{2})] ([^:]{1,16}): (.*)$")

        /** 구형 `[HH:mm:ss] source: text` */
        private val LINE_REGEX = Regex("^\\[(\\d{2}:\\d{2}:\\d{2})] ([^:]{1,16}): (.*)$")

        /** 날짜가 있으면 `[YYYY-MM-DD HH:mm:ss] source: text`, 없으면 구형 `[HH:mm:ss] source: text`. 줄바꿈은 공백으로 접고 비밀값 패턴은 가린다. */
        fun formatLine(entry: LogEntry): String {
            val oneLine = entry.text.replace("\r", " ").replace("\n", " ")
            val stamp = if (entry.date.isNotEmpty()) "${entry.date} ${entry.time}" else entry.time
            return "[$stamp] ${entry.source}: ${CrashReport.redact(oneLine)}"
        }

        /**
         * 한 줄을 해석한다. 날짜가 있는 새 형식은 그 날짜를, 구형 `[HH:mm:ss]` 형식은 날짜 없음(`""`)으로 둔다.
         */
        fun parseLine(line: String): LogEntry? = parseLine(line, null)

        /**
         * 한 줄을 해석한다. 날짜가 있는 새 형식은 그 날짜를, 구형 `[HH:mm:ss]` 형식은 [defaultDate]
         * (없으면 빈 문자열)를 날짜로 채운다.
         */
        fun parseLine(line: String, defaultDate: String?): LogEntry? {
            val trimmed = line.trimEnd('\r')
            DATED_LINE_REGEX.matchEntire(trimmed)?.let { m ->
                return LogEntry(0, m.groupValues[2], m.groupValues[3], m.groupValues[4], m.groupValues[1])
            }
            val m = LINE_REGEX.matchEntire(trimmed) ?: return null
            return LogEntry(0, m.groupValues[1], m.groupValues[2], m.groupValues[3], defaultDate ?: "")
        }
    }
}
