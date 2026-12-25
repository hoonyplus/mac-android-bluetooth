package com.hoonyplus.macble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {

    private val context = CrashContext(
        time = "2026-12-25 14:00:00 +0900",
        appVersion = "0.2.2",
        versionCode = 4,
        device = "samsung SM-G930S",
        android = "Android 11 (SDK 30)"
    )

    @Test
    fun buildsHeaderRecentLogAndStack() {
        val report = CrashReport.build(
            IllegalStateException("boom"),
            listOf("[10:00:00] HID: connect(MacBook) → true"),
            context
        )
        assertTrue(report.startsWith(CrashReport.HEADER_TITLE))
        assertTrue(report.contains("time: 2026-12-25 14:00:00 +0900"))
        assertTrue(report.contains("app: 0.2.2 (4)"))
        assertTrue(report.contains("device: samsung SM-G930S"))
        assertTrue(report.contains("android: Android 11 (SDK 30)"))
        assertTrue(report.contains(CrashReport.LOG_SECTION))
        assertTrue(report.contains("[10:00:00] HID: connect(MacBook) → true"))
        assertTrue(report.contains(CrashReport.STACK_SECTION))
        assertTrue(report.contains("java.lang.IllegalStateException: boom"))
        assertTrue(report.contains("at com.hoonyplus.macble.CrashReportTest"))
    }

    @Test
    fun parsesTimeAndExceptionSummary() {
        val report = CrashReport.build(RuntimeException("crash!"), emptyList(), context)
        assertEquals("2026-12-25 14:00:00 +0900", CrashReport.parseTime(report))
        assertEquals("java.lang.RuntimeException: crash!", CrashReport.parseException(report))
    }

    @Test
    fun parseHandlesMissingSections() {
        assertNull(CrashReport.parseTime("no header here"))
        assertNull(CrashReport.parseException("no stack here"))
        assertEquals("??", CrashReport.parseException("${CrashReport.STACK_SECTION}\n\n??"))
    }

    @Test
    fun buildWithNoLogsStillValid() {
        val report = CrashReport.build(Error(), emptyList(), context)
        assertTrue(report.contains(CrashReport.LOG_SECTION))
        assertEquals("java.lang.Error", CrashReport.parseException(report))
    }

    @Test
    fun redactsSlackTokensAndSecrets() {
        val header = CrashReport.redact("Authorization: Bearer xoxb-1234567890-abcdef")
        assertEquals("Authorization: Bearer ***", header)
        assertFalse(header.contains("xoxb-1234567890"))

        val raw = "app=xapp-1-A123456-987654-abcdef123456 " +
            "bot=xoxb-1234567890-abcdef token=supersecrettoken password: hunter2hunter2"
        val masked = CrashReport.redact(raw)
        assertFalse(masked.contains("xapp-1-A123456"))
        assertFalse(masked.contains("xoxb-1234567890"))
        assertFalse(masked.contains("supersecrettoken"))
        assertFalse(masked.contains("hunter2hunter2"))
        assertTrue(masked.contains("xapp-***"))
        assertTrue(masked.contains("xox?-***"))
        assertTrue(masked.contains("token=***"))
        assertTrue(masked.contains("password: ***"))
    }

    @Test
    fun redactionAppliesToLogAndStackInReport() {
        val report = CrashReport.build(
            IllegalStateException("leaked xoxb-1234567890-abcdef"),
            listOf("[10:00:00] Slack: xapp-1-A123456-987654-abcdef123456"),
            context
        )
        assertFalse(report.contains("xoxb-1234567890"))
        assertFalse(report.contains("xapp-1-A123456"))
    }

    @Test
    fun logLineFormatAndParseRoundTrip() {
        val line = LogStore.formatLine(LogEntry(1, "12:34:56", "HID", "connect(MacBook) → true"))
        assertEquals("[12:34:56] HID: connect(MacBook) → true", line)
        val parsed = LogStore.parseLine(line)!!
        assertEquals("12:34:56", parsed.time)
        assertEquals("HID", parsed.source)
        assertEquals("connect(MacBook) → true", parsed.text)
    }

    @Test
    fun logLineFormatCollapsesNewlinesAndRedacts() {
        val line = LogStore.formatLine(LogEntry(1, "12:34:56", "Slack", "a\nb xoxb-1234567890-abcdef"))
        assertFalse(line.contains("\n"))
        assertEquals("[12:34:56] Slack: a b xox?-***", line)
    }

    @Test
    fun parseLineRejectsJunk() {
        assertNull(LogStore.parseLine("random text"))
        assertNull(LogStore.parseLine("[bad] HID: x"))
    }

    @Test
    fun logStoreRestoresFromPersistenceAndSavesOnAdd() {
        val fake = FakePersistence(
            mutableListOf(
                "[09:00:00] HID: first",
                "[09:00:01] Slack: second",
                "junk line"
            )
        )
        val store = LogStore(fake) { 0L }
        assertEquals(2, store.logs.value.size)
        assertEquals("first", store.logs.value[0].text)
        assertTrue(store.logs.value[0].id != store.logs.value[1].id)

        store.add("HID", "third")
        assertEquals(3, store.logs.value.size)
        assertEquals(3, fake.saved.size)
        assertTrue(fake.saved.last().endsWith("HID: third"))
    }

    @Test
    fun logStoreKeepsLast300AndTrimsSaved() {
        val fake = FakePersistence(mutableListOf())
        val store = LogStore(fake) { 0L }
        repeat(305) { store.add("HID", "line $it") }
        assertEquals(LogStore.MAX_ENTRIES, store.logs.value.size)
        assertEquals("line 5", store.logs.value.first().text)
        assertEquals("line 304", store.logs.value.last().text)
        assertEquals(LogStore.MAX_ENTRIES, fake.saved.size)
        assertEquals(LogStore.MAX_ENTRIES, store.snapshotLines().size)
    }

    private class FakePersistence(private val lines: MutableList<String>) : LogStore.Persistence {
        var saved: List<String> = emptyList()
        override fun loadLines(): List<String> = lines.toList()
        override fun requestSave(lines: List<String>) {
            saved = lines
        }
    }
}
