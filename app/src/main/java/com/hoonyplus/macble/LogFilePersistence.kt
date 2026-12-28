package com.hoonyplus.macble

import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * v0.3.3: **날짜별 로그 파일 저장소**.
 *
 * - `baseDir/logs/YYYY-MM-DD.log` (UTF-8) — 하루 한 파일.
 * - 최근 [maxDays]일(기본 30일, 오늘 포함)만 보관하고 그보다 오래된 날짜 파일은 지운다.
 * - 하루 최대 [maxLinesPerDay]줄(기본 2,000줄) 안전 캡 — 넘으면 오래된 줄부터 버린다.
 * - 예전 단일 파일 `baseDir/macble-log.txt` 가 있으면 첫 접근 때 오늘 날짜 파일로 옮기고 지운다
 *   (구형 `[HH:mm:ss] source: text` 라인은 날짜가 없으므로 오늘 날짜로 복원, 날짜가 있는 라인은 그 날짜 유지).
 * - 저장은 [minIntervalMs] 간격으로 합쳐 백그라운드 스레드에서 한다. 지우기는 즉시 파일에 반영한다.
 * - 저장 실패는 앱 동작에 영향을 주지 않는다.
 */
class LogFilePersistence(
    private val baseDir: File,
    private val minIntervalMs: Long = 500L,
    private val maxDays: Int = LogStore.RETENTION_DAYS,
    private val maxLinesPerDay: Int = LogStore.MAX_DAY_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis
) : LogStore.DailyPersistence {

    private val logsDir = File(baseDir, "logs")
    private val legacyFile = File(baseDir, "macble-log.txt")
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "macble-log-save").apply { isDaemon = true }
    }

    private val lock = Any()

    private sealed class Op {
        class Save(val lines: List<String>) : Op()
        object Delete : Op()
    }

    /** 날짜별로 아직 파일에 반영하지 않은 마지막 작업(저장/삭제). [lock] 으로 보호. */
    private val pending = LinkedHashMap<String, Op>()
    private var deleteAllPending = false
    private var scheduled = false
    private var lastSaveAt = 0L
    private var migrated = false

    private fun today(): String = synchronized(dateFormat) { dateFormat.format(Date(clock())) }

    private fun dayFile(date: String): File = File(logsDir, "$date.log")

    // ── LogStore.Persistence (구형 인터페이스 호환) ──────────────────

    override fun loadLines(): List<String> = loadDayLines(today())

    override fun requestSave(lines: List<String>) = requestSaveDay(today(), lines)

    override fun flush() {
        synchronized(lock) { writePendingLocked() }
    }

    // ── LogStore.DailyPersistence ────────────────────────────────────

    override fun loadDayLines(date: String): List<String> = synchronized(lock) {
        ensureMigratedLocked()
        cleanupOldLocked()
        val f = dayFile(date)
        try {
            if (f.isFile) f.readLines(Charsets.UTF_8) else emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override fun availableDates(): List<String> = synchronized(lock) {
        ensureMigratedLocked()
        cleanupOldLocked()
        val files = logsDir.listFiles() ?: return emptyList()
        files.asSequence()
            .filter { it.isFile && DAY_FILE_REGEX.matches(it.name) && it.length() > 0 }
            .map { it.name.removeSuffix(".log") }
            .sortedDescending()
            .toList()
    }

    override fun requestSaveDay(date: String, lines: List<String>) {
        synchronized(lock) {
            pending[date] = Op.Save(lines.takeLast(maxLinesPerDay))
            scheduleLocked()
        }
    }

    override fun requestDeleteDay(date: String) {
        synchronized(lock) {
            // 대기 중인 저장이 있으면 지우기가 이긴다(같은 날짜 저장을 취소하고 삭제로 바꾼다).
            pending[date] = Op.Delete
            try {
                dayFile(date).delete()
            } catch (_: Throwable) {
            }
        }
    }

    override fun requestDeleteAll() {
        synchronized(lock) {
            pending.clear()
            deleteAllPending = true
            deleteAllDayFilesLocked()
            try {
                if (legacyFile.isFile) legacyFile.delete()
            } catch (_: Throwable) {
            }
        }
    }

    // ── 내부 ─────────────────────────────────────────────────────────

    private fun scheduleLocked() {
        if (scheduled) return
        scheduled = true
        val now = System.currentTimeMillis()
        val delay = if (lastSaveAt == 0L) 0L else (lastSaveAt + minIntervalMs - now).coerceAtLeast(0L)
        try {
            executor.schedule({ synchronized(lock) { writePendingLocked() } }, delay, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            scheduled = false
        }
    }

    /** 대기 중인 저장·삭제를 파일에 반영한다. [lock] 안에서 호출한다. */
    private fun writePendingLocked() {
        scheduled = false
        try {
            ensureMigratedLocked()
            if (deleteAllPending) {
                deleteAllPending = false
                deleteAllDayFilesLocked()
            }
            if (pending.isNotEmpty()) {
                logsDir.mkdirs()
                for ((date, op) in pending) {
                    when (op) {
                        is Op.Delete -> try {
                            dayFile(date).delete()
                        } catch (_: Throwable) {
                        }
                        is Op.Save -> writeDayFileLocked(date, op.lines)
                    }
                }
                pending.clear()
                lastSaveAt = System.currentTimeMillis()
            }
            cleanupOldLocked()
        } catch (_: Throwable) {
            // 무시: 로그 영속화 실패로 앱이 죽으면 안 된다.
        }
    }

    private fun writeDayFileLocked(date: String, lines: List<String>) {
        try {
            logsDir.mkdirs()
            val target = dayFile(date)
            val capped = lines.takeLast(maxLinesPerDay)
            val body = if (capped.isEmpty()) "" else capped.joinToString("\n") + "\n"
            val tmp = File(logsDir, "$date.log.tmp")
            tmp.writeText(body, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(body, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    private fun deleteAllDayFilesLocked() {
        try {
            val files = logsDir.listFiles() ?: return
            for (f in files) {
                if (f.isFile && (DAY_FILE_REGEX.matches(f.name) || f.name.endsWith(".log.tmp"))) {
                    try {
                        f.delete()
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** 보관 기간(최근 [maxDays]일, 오늘 포함)을 넘긴 날짜 파일을 지운다. [lock] 안에서 호출한다. */
    private fun cleanupOldLocked() {
        val files = logsDir.listFiles() ?: return
        val todayDate = try {
            LocalDate.parse(today())
        } catch (_: Throwable) {
            return
        }
        val cutoff = todayDate.minusDays((maxDays - 1).coerceAtLeast(1).toLong())
        for (f in files) {
            if (!f.isFile || !DAY_FILE_REGEX.matches(f.name)) continue
            val date = f.name.removeSuffix(".log")
            val d = try {
                LocalDate.parse(date)
            } catch (_: Throwable) {
                continue
            }
            if (d.isBefore(cutoff)) {
                try {
                    f.delete()
                } catch (_: Throwable) {
                }
                pending.remove(date)
            }
        }
    }

    /**
     * 예전 단일 파일 `macble-log.txt` 를 날짜별 파일로 옮긴다(한 번만).
     * 날짜 없는 `[HH:mm:ss]` 라인은 오늘 날짜로 복원한다.
     */
    private fun ensureMigratedLocked() {
        if (migrated) return
        migrated = true
        try {
            if (!legacyFile.isFile) return
            val legacyEntries = legacyFile.readLines(Charsets.UTF_8)
                .mapNotNull { LogStore.parseLine(it, null) }
            if (legacyEntries.isEmpty()) {
                legacyFile.delete()
                return
            }
            val todayStr = today()
            val byDate = legacyEntries
                .map { LogEntry(0, it.time, it.source, it.text, it.date.ifEmpty { todayStr }) }
                .groupBy { it.date }
            for ((date, entries) in byDate) {
                val existing = dayFile(date).let { f ->
                    try {
                        if (f.isFile) f.readLines(Charsets.UTF_8) else emptyList()
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
                // 구형 파일의 라인이 그날 파일에 이미 있던 라인보다 오래됐다고 보고 앞에 붙인다.
                val merged = (entries.map { LogStore.formatLine(it) } + existing).takeLast(maxLinesPerDay)
                writeDayFileLocked(date, merged)
            }
            legacyFile.delete()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private val DAY_FILE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}\\.log$")
    }
}
