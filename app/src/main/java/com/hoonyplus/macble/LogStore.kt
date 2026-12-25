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
    val text: String
)

/**
 * 앱 화면의 로그 목록(최근 300줄). 토큰 같은 비밀값은 여기에 넣지 않는다.
 *
 * [persistence] 를 넘기면 최근 로그를 파일에 비동기·저빈도로 저장하고,
 * 앱 재시작 때 그 파일에서 최근 로그를 복원해 화면과 크래시 리포트에 이어 보여 준다.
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

    private val counter = AtomicLong(0)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs = _logs.asStateFlow()

    init {
        if (persistence != null) {
            try {
                for (line in persistence.loadLines().takeLast(MAX_ENTRIES)) {
                    val parsed = parseLine(line) ?: continue
                    _logs.update { it + parsed.copy(id = counter.incrementAndGet()) }
                }
            } catch (_: Throwable) {
                // 복원 실패는 무시하고 빈 로그로 시작한다.
            }
        }
    }

    fun add(source: String, text: String) {
        val time = synchronized(timeFormat) { timeFormat.format(Date(clock())) }
        val entry = LogEntry(counter.incrementAndGet(), time, source, text)
        _logs.update { current -> (current + entry).takeLast(MAX_ENTRIES) }
        saveAsync()
    }

    /** 파일·크래시 리포트용 최근 로그 줄 목록 (비밀값 패턴은 가림). */
    fun snapshotLines(): List<String> = _logs.value.map { formatLine(it) }

    private fun saveAsync() {
        try {
            persistence?.requestSave(snapshotLines())
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val MAX_ENTRIES = 300
        private val LINE_REGEX = Regex("^\\[(\\d{2}:\\d{2}:\\d{2})] ([^:]{1,16}): (.*)$")

        /** `[HH:mm:ss] source: text` 한 줄. 줄바꿈은 공백으로 접고 비밀값 패턴은 가린다. */
        fun formatLine(entry: LogEntry): String {
            val oneLine = entry.text.replace("\r", " ").replace("\n", " ")
            return "[${entry.time}] ${entry.source}: ${CrashReport.redact(oneLine)}"
        }

        fun parseLine(line: String): LogEntry? {
            val m = LINE_REGEX.matchEntire(line.trimEnd('\r')) ?: return null
            return LogEntry(0, m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
    }
}
