package com.hoonyplus.macble

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v0.3.3: 날짜별 로그 저장소·계층 그룹(시간대/날짜/월)·자정 롤오버·30일 보관·구형 파일 마이그레이션·
 * 지우기(오늘/날짜/전체) 단위 테스트.
 */
class LogDatedStoreTest {

    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        for (dir in tempDirs) dir.deleteRecursively()
    }

    private fun newDir(): File {
        val dir = Files.createTempDirectory("macble-log-test").toFile()
        tempDirs.add(dir)
        return dir
    }

    private fun millisOf(local: String): Long =
        LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun newPersistence(dir: File, clock: () -> Long): LogFilePersistence =
        LogFilePersistence(baseDir = dir, minIntervalMs = 0L, clock = clock)

    // ── 라인 포맷/파싱 ──────────────────────────────────────────────

    @Test
    fun datedLineFormatAndParseRoundTrip() {
        val entry = LogEntry(1, "22:13:05", "BLE", "GATT 서비스 등록 완료", "2026-12-28")
        val line = LogStore.formatLine(entry)
        assertEquals("[2026-12-28 22:13:05] BLE: GATT 서비스 등록 완료", line)

        val parsed = LogStore.parseLine(line)!!
        assertEquals("2026-12-28", parsed.date)
        assertEquals("22:13:05", parsed.time)
        assertEquals("BLE", parsed.source)
        assertEquals("GATT 서비스 등록 완료", parsed.text)
    }

    @Test
    fun legacyLineGetsDefaultDateAndKeepsLegacyFormatWithoutOne() {
        val withDefault = LogStore.parseLine("[09:00:00] HID: first", "2026-12-28")!!
        assertEquals("2026-12-28", withDefault.date)
        assertEquals("09:00:00", withDefault.time)
        assertEquals("HID", withDefault.source)
        assertEquals("first", withDefault.text)

        val noDate = LogStore.parseLine("[09:00:00] HID: first")!!
        assertEquals("", noDate.date)
        // 날짜가 없는 구형 라인은 구형 포맷 그대로 다시 쓴다.
        assertEquals("[09:00:00] HID: first", LogStore.formatLine(noDate))

        // 날짜가 있는 라인은 defaultDate 보다 라인 자체의 날짜를 우선한다.
        val ownDate = LogStore.parseLine("[2026-12-27 23:59:59] Slack: hi", "2026-12-28")!!
        assertEquals("2026-12-27", ownDate.date)
    }

    @Test
    fun parseLineRejectsJunkInBothFormats() {
        assertNull(LogStore.parseLine("random text"))
        assertNull(LogStore.parseLine("[2026-12-28] HID: no time"))
        assertNull(LogStore.parseLine("[bad] HID: x"))
    }

    // ── 그룹핑 (시간대/날짜/월, 빈 시간대 숨김) ─────────────────────

    private fun e(id: Long, date: String, time: String, text: String = "t$id") =
        LogEntry(id, time, "HID", text, date)

    @Test
    fun groupByHourSortsNewestFirstAndHidesEmptyHours() {
        val entries = listOf(
            e(1, "2026-12-28", "09:05:00"),
            e(2, "2026-12-28", "21:10:00"),
            e(3, "2026-12-28", "21:20:00"),
            e(4, "2026-12-28", "22:13:05")
        )
        val groups = LogGrouping.groupByHour(entries)
        assertEquals(listOf(22, 21, 9), groups.map { it.hour })
        assertEquals(listOf("22시", "21시", "9시"), groups.map { it.label })
        assertEquals(listOf(1, 2, 1), groups.map { it.count })
        // 빈 시간대(0~8, 10~20, 23)는 만들지 않는다.
        assertTrue(groups.none { it.hour == 0 || it.hour == 8 || it.hour == 10 || it.hour == 20 || it.hour == 23 })
        // 같은 시간대 안의 로그는 원래 순서를 유지한다.
        assertEquals(listOf(2L, 3L), groups.first { it.hour == 21 }.entries.map { it.id })
    }

    @Test
    fun hourOfParsesTimeAndRejectsInvalid() {
        assertEquals(22, LogGrouping.hourOf("22:13:05"))
        assertEquals(9, LogGrouping.hourOf("09:00:00"))
        assertEquals(0, LogGrouping.hourOf("00:00:00"))
        assertNull(LogGrouping.hourOf(""))
        assertNull(LogGrouping.hourOf("xx:00:00"))
        assertNull(LogGrouping.hourOf("24:00:00"))
    }

    @Test
    fun groupByDateSortsNewestFirstAndFallsBackForUndatedEntries() {
        val entries = listOf(
            e(1, "2026-12-26", "10:00:00"),
            e(2, "2026-12-27", "11:00:00"),
            e(3, "", "12:00:00"), // 날짜 없는 구형 라인 → fallbackDate
            e(4, "2026-12-27", "12:30:00")
        )
        val groups = LogGrouping.groupByDate(entries, fallbackDate = "2026-12-28")
        assertEquals(listOf("2026-12-28", "2026-12-27", "2026-12-26"), groups.map { it.date })
        assertEquals(listOf(1, 2, 1), groups.map { it.count })
    }

    @Test
    fun groupDatesByMonthBuildsMonthThenDateHierarchy() {
        val dates = listOf("2026-12-27", "2026-12-26", "2026-11-30", "2026-12-27", "not-a-date")
        val months = LogGrouping.groupDatesByMonth(dates)
        assertEquals(listOf("2026-12", "2026-11"), months.map { it.month })
        assertEquals(listOf("2026-12-27", "2026-12-26"), months[0].dates)
        assertEquals(listOf("2026-11-30"), months[1].dates)
        assertEquals(2, months[0].count)
        assertEquals(1, months[1].count)
    }

    // ── 날짜별 저장·복원 ────────────────────────────────────────────

    @Test
    fun dailyStoreSavesToDayFileAndRestoresToday() {
        val dir = newDir()
        val t1 = millisOf("2026-12-28T22:13:05")
        val t2 = millisOf("2026-12-28T22:14:00")
        var now = t1
        val clock = { now }
        val p1 = newPersistence(dir, clock)
        val store1 = LogStore(p1, clock)
        store1.add("BLE", "GATT 서비스 등록 완료")
        now = t2
        store1.add("Slack", "단축키 명령 !log → CTRL+ALT+E xoxb-1234567890-abcdef")
        p1.flush()

        val file = File(File(dir, "logs"), "2026-12-28.log")
        assertTrue(file.isFile)
        val lines = file.readLines(Charsets.UTF_8)
        assertEquals(2, lines.size)
        assertEquals("[2026-12-28 22:13:05] BLE: GATT 서비스 등록 완료", lines[0])
        assertTrue(lines[1].startsWith("[2026-12-28 22:14:00] Slack: "))
        // 비밀값 패턴은 파일에도 가려 쓴다.
        assertFalse(lines[1].contains("xoxb-1234567890"))
        assertTrue(lines[1].contains("xox?-***"))

        // 같은 폴더로 새로 시작하면 오늘 로그가 복원된다.
        val p2 = newPersistence(dir, clock)
        val store2 = LogStore(p2, clock)
        assertEquals(2, store2.logs.value.size)
        assertEquals("2026-12-28", store2.logs.value[0].date)
        assertEquals("22:13:05", store2.logs.value[0].time)
        assertEquals("GATT 서비스 등록 완료", store2.logs.value[0].text)
        assertEquals("Slack", store2.logs.value[1].source)
        assertTrue(store2.pastDates.value.isEmpty())
        p2.flush()
    }

    @Test
    fun midnightRolloverStartsNewDayAndMovesYesterdayToPastDates() {
        val dir = newDir()
        var now = millisOf("2026-12-28T23:59:30")
        val clock = { now }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "어제 로그")
        store.add("HID", "어제 로그 2")
        assertEquals(2, store.logs.value.size)

        // 자정이 지나 새 로그가 들어오면 오늘 목록은 새 날짜 기준으로 다시 시작한다.
        now = millisOf("2026-12-29T00:00:20")
        store.add("BLE", "오늘 첫 로그")

        assertEquals(1, store.logs.value.size)
        assertEquals("2026-12-29", store.logs.value[0].date)
        assertEquals("오늘 첫 로그", store.logs.value[0].text)
        assertEquals(listOf("2026-12-28"), store.pastDates.value)
        assertEquals("2026-12-29", store.today())

        p.flush()
        val logsDir = File(dir, "logs")
        val day1 = File(logsDir, "2026-12-28.log").readLines(Charsets.UTF_8)
        val day2 = File(logsDir, "2026-12-29.log").readLines(Charsets.UTF_8)
        assertEquals(2, day1.size)
        assertEquals(1, day2.size)

        // 어제 로그는 과거 날짜로 읽힌다.
        val yesterday = store.loadDay("2026-12-28")
        assertEquals(listOf("어제 로그", "어제 로그 2"), yesterday.map { it.text })
        assertEquals("2026-12-28", yesterday[0].date)
    }

    @Test
    fun perDayCapTrimsOldestBeyond2000Lines() {
        val dir = newDir()
        val clock = { millisOf("2026-12-28T10:00:00") }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        repeat(LogStore.MAX_DAY_ENTRIES + 5) { store.add("HID", "line $it") }

        assertEquals(LogStore.MAX_DAY_ENTRIES, store.logs.value.size)
        assertEquals("line 5", store.logs.value.first().text)
        assertEquals("line ${LogStore.MAX_DAY_ENTRIES + 4}", store.logs.value.last().text)

        p.flush()
        val lines = File(File(dir, "logs"), "2026-12-28.log").readLines(Charsets.UTF_8)
        assertEquals(LogStore.MAX_DAY_ENTRIES, lines.size)
        assertTrue(lines.first().endsWith("HID: line 5"))
        assertTrue(lines.last().endsWith("HID: line ${LogStore.MAX_DAY_ENTRIES + 4}"))
    }

    // ── 30일 보관·정리 ──────────────────────────────────────────────

    @Test
    fun thirtyDayRetentionDeletesFilesOlderThan30Days() {
        val dir = newDir()
        val logsDir = File(dir, "logs").apply { mkdirs() }
        val clock = { millisOf("2026-12-28T22:00:00") }
        // 오늘 2026-12-28 기준: 30일 전(2026-11-28)은 삭제, 29일 전(2026-11-29)은 보관.
        val tooOld = File(logsDir, "2026-11-28.log").apply { writeText("[2026-11-28 09:00:00] HID: old\n") }
        val keepBoundary = File(logsDir, "2026-11-29.log").apply { writeText("[2026-11-29 09:00:00] HID: keep\n") }
        val todayFile = File(logsDir, "2026-12-28.log").apply { writeText("[2026-12-28 09:00:00] HID: today\n") }
        val junk = File(logsDir, "notes.txt").apply { writeText("not a day file") }

        val p = newPersistence(dir, clock)
        val dates = p.availableDates()

        assertFalse(tooOld.exists())
        assertTrue(keepBoundary.exists())
        assertTrue(todayFile.exists())
        assertTrue("날짜 파일이 아닌 파일은 건드리지 않는다", junk.exists())
        assertEquals(listOf("2026-12-28", "2026-11-29"), dates)
    }

    @Test
    fun availableDatesIsSortedNewestFirstAndSkipsEmptyFiles() {
        val dir = newDir()
        val logsDir = File(dir, "logs").apply { mkdirs() }
        val clock = { millisOf("2026-12-28T22:00:00") }
        File(logsDir, "2026-12-26.log").writeText("[2026-12-26 09:00:00] HID: a\n")
        File(logsDir, "2026-12-27.log").writeText("[2026-12-27 09:00:00] HID: b\n")
        File(logsDir, "2026-12-28.log").writeText("")

        val p = newPersistence(dir, clock)
        assertEquals(listOf("2026-12-27", "2026-12-26"), p.availableDates())
    }

    // ── 구형 단일 파일 마이그레이션 ────────────────────────────────

    @Test
    fun legacySingleFileIsMigratedIntoTodayDateFile() {
        val dir = newDir()
        val legacy = File(dir, "macble-log.txt")
        legacy.writeText(
            "[09:00:00] HID: first\n" +
                "[09:00:01] Slack: second\n" +
                "junk line\n" +
                "[09:00:02] BLE: third\n",
            Charsets.UTF_8
        )
        val clock = { millisOf("2026-12-28T22:00:00") }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)

        // 날짜 없는 구형 라인 → 오늘 날짜(2026-12-28)로 복원.
        assertEquals(3, store.logs.value.size)
        assertEquals(listOf("first", "second", "third"), store.logs.value.map { it.text })
        assertTrue(store.logs.value.all { it.date == "2026-12-28" })

        assertFalse("구형 파일은 마이그레이션 후 지운다", legacy.exists())
        val file = File(File(dir, "logs"), "2026-12-28.log")
        assertTrue(file.isFile)
        val lines = file.readLines(Charsets.UTF_8)
        assertEquals(
            listOf(
                "[2026-12-28 09:00:00] HID: first",
                "[2026-12-28 09:00:01] Slack: second",
                "[2026-12-28 09:00:02] BLE: third"
            ),
            lines
        )
        assertEquals(listOf("2026-12-28"), p.availableDates())
    }

    @Test
    fun legacyMigrationKeepsDatedLinesAndMergesBeforeExistingTodayFile() {
        val dir = newDir()
        val logsDir = File(dir, "logs").apply { mkdirs() }
        File(logsDir, "2026-12-28.log").writeText("[2026-12-28 10:00:00] BLE: later\n")
        File(dir, "macble-log.txt").writeText(
            "[08:00:00] HID: legacy one\n" +
                "[2026-12-27 23:00:00] Slack: yesterday dated\n",
            Charsets.UTF_8
        )
        val clock = { millisOf("2026-12-28T22:00:00") }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)

        assertEquals("구형 파일은 오늘 날짜로, 날짜가 있는 라인은 그 날짜 유지", listOf("2026-12-27"), store.pastDates.value)
        val yesterday = store.loadDay("2026-12-27")
        assertEquals(1, yesterday.size)
        assertEquals("yesterday dated", yesterday[0].text)

        val merged = File(logsDir, "2026-12-28.log").readLines(Charsets.UTF_8)
        assertEquals(2, merged.size)
        assertEquals("[2026-12-28 08:00:00] HID: legacy one", merged[0])
        assertEquals("[2026-12-28 10:00:00] BLE: later", merged[1])
        // 오늘 로그에는 구형 라인 + 기존 오늘 파일 라인이 시간순으로 모두 있다.
        assertEquals(listOf("legacy one", "later"), store.logs.value.map { it.text })
        assertFalse(File(dir, "macble-log.txt").exists())
    }

    // ── 지우기 ──────────────────────────────────────────────────────

    @Test
    fun clearTodayEmptiesMemoryAndDeletesTodayFile() {
        val dir = newDir()
        val clock = { millisOf("2026-12-28T22:00:00") }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "하나")
        store.add("HID", "둘")
        p.flush()
        val todayFile = File(File(dir, "logs"), "2026-12-28.log")
        assertTrue(todayFile.exists())

        store.clearToday()
        p.flush()

        assertTrue(store.logs.value.isEmpty())
        assertTrue(store.pastDates.value.isEmpty())
        assertFalse("오늘 파일도 삭제된다", todayFile.exists())
        // 지운 뒤 새 로그를 다시 넣으면 오늘 파일이 새로 생긴다.
        store.add("HID", "다시")
        p.flush()
        assertEquals(listOf("다시"), store.logs.value.map { it.text })
        assertEquals(1, todayFile.readLines(Charsets.UTF_8).size)
    }

    @Test
    fun clearDayDeletesOnlyThatPastDate() {
        val dir = newDir()
        var now = millisOf("2026-12-27T21:00:00")
        val clock = { now }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "그제")
        store.add("HID", "그제2")
        now = millisOf("2026-12-28T22:00:00")
        store.add("HID", "오늘")
        p.flush()
        assertEquals(listOf("2026-12-27"), store.pastDates.value)

        store.clearDay("2026-12-27")
        p.flush()

        assertTrue(store.pastDates.value.isEmpty())
        val logsDir = File(dir, "logs")
        assertFalse(File(logsDir, "2026-12-27.log").exists())
        assertTrue(File(logsDir, "2026-12-28.log").exists())
        assertEquals(listOf("오늘"), store.logs.value.map { it.text })
    }

    @Test
    fun clearAllDeletesTodayAndEveryPastDate() {
        val dir = newDir()
        var now = millisOf("2026-12-26T10:00:00")
        val clock = { now }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "26일")
        now = millisOf("2026-12-27T10:00:00")
        store.add("HID", "27일")
        now = millisOf("2026-12-28T10:00:00")
        store.add("HID", "28일")
        p.flush()
        assertEquals(listOf("2026-12-27", "2026-12-26"), store.pastDates.value)

        store.clearAll()
        p.flush()

        assertTrue(store.logs.value.isEmpty())
        assertTrue(store.pastDates.value.isEmpty())
        val logsDir = File(dir, "logs")
        val remaining = logsDir.listFiles()?.filter { it.name.endsWith(".log") } ?: emptyList()
        assertTrue("모든 날짜 파일이 삭제된다", remaining.isEmpty())

        // 새로 시작해도 아무것도 복원되지 않는다.
        val store2 = LogStore(newPersistence(dir, clock), clock)
        assertTrue(store2.logs.value.isEmpty())
        assertTrue(store2.pastDates.value.isEmpty())
    }

    @Test
    fun clearAllThenAddKeepsOnlyNewTodayLog() {
        val dir = newDir()
        val clock = { millisOf("2026-12-28T22:00:00") }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "지울 로그")
        store.clearAll()
        store.add("HID", "새 로그")
        p.flush()

        val lines = File(File(dir, "logs"), "2026-12-28.log").readLines(Charsets.UTF_8)
        assertEquals(1, lines.size)
        assertTrue(lines[0].endsWith("HID: 새 로그"))
        assertEquals(listOf("새 로그"), store.logs.value.map { it.text })
    }

    // ── 과거 조회·줄 수·크래시 스냅샷 ───────────────────────────────

    @Test
    fun dayCountsCountsLinesPerPastDateAndLoadDayParsesThem() {
        val dir = newDir()
        var now = millisOf("2026-12-27T21:00:00")
        val clock = { now }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        store.add("HID", "어제1")
        now = millisOf("2026-12-27T22:00:00")
        store.add("BLE", "어제2")
        store.add("BLE", "어제3")
        now = millisOf("2026-12-28T09:00:00")
        store.add("HID", "오늘1")
        p.flush()

        val counts = store.dayCounts()
        assertEquals(mapOf("2026-12-27" to 3), counts)

        val day = store.loadDay("2026-12-27")
        assertEquals(listOf("어제1", "어제2", "어제3"), day.map { it.text })
        assertEquals(listOf("21:00:00", "22:00:00", "22:00:00"), day.map { it.time })
        // 오늘 날짜는 메모리 로그를 그대로 돌려준다.
        assertEquals(listOf("오늘1"), store.loadDay("2026-12-28").map { it.text })
        // 없는 날짜는 빈 목록.
        assertTrue(store.loadDay("2026-12-01").isEmpty())
    }

    @Test
    fun snapshotLinesKeepsLast300AcrossDays() {
        val dir = newDir()
        var now = millisOf("2026-12-27T23:00:00")
        val clock = { now }
        val p = newPersistence(dir, clock)
        val store = LogStore(p, clock)
        repeat(200) { store.add("HID", "d1-$it") }
        now = millisOf("2026-12-28T09:00:00")
        repeat(150) { store.add("HID", "d2-$it") }
        p.flush()

        val snap = store.snapshotLines()
        assertEquals(LogStore.MAX_ENTRIES, snap.size)
        // 200 + 150 = 350줄 중 마지막 300줄 → d1의 50번째부터.
        assertTrue(snap.first().endsWith("HID: d1-50"))
        assertTrue(snap.last().endsWith("HID: d2-149"))
        assertTrue(snap.first().startsWith("[2026-12-27 23:00:00] HID: "))
    }

    @Test
    fun logStoreWithoutPersistenceWorksInMemory() {
        val store = LogStore()
        store.add("HID", "메모리만")
        assertEquals(1, store.logs.value.size)
        assertEquals("메모리만", store.logs.value[0].text)
        // persistence 가 없으면 날짜별 API 는 빈 결과.
        assertTrue(store.pastDates.value.isEmpty())
        assertTrue(store.loadDay("1999-01-01").isEmpty())
        store.clearAll()
        assertTrue(store.logs.value.isEmpty())
    }

    @Test
    fun legacyFlatPersistenceStillWorksWithLegacyLineFormat() {
        val saved = ArrayList<List<String>>()
        val fake = object : LogStore.Persistence {
            val lines = mutableListOf("[12:00:00] HID: old")
            override fun loadLines(): List<String> = lines.toList()
            override fun requestSave(lines: List<String>) {
                saved.add(lines)
            }
        }
        val store = LogStore(fake) { millisOf("2026-12-28T22:13:05") }
        assertEquals(1, store.logs.value.size)
        assertEquals("", store.logs.value[0].date)
        store.add("HID", "new")
        assertEquals(2, store.logs.value.size)
        // 구형 단일 파일 모드에서는 날짜 없는 구형 포맷으로 저장한다.
        assertEquals("[22:13:05] HID: new", saved.last().last())
        assertEquals("[12:00:00] HID: old", saved.last().first())
        assertNotNull(store.snapshotLines().firstOrNull())
    }
}
