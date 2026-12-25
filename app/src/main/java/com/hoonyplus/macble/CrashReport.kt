package com.hoonyplus.macble

import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 크래시 리포트 머리말에 넣는 기본 상황. */
data class CrashContext(
    val time: String,
    val appVersion: String,
    val versionCode: Long,
    val device: String,
    val android: String
)

/**
 * 크래시 리포트 텍스트 생성·해석 (Android 의존 없음 → JVM 단위 테스트 가능).
 *
 * 파일 형식:
 * ```
 * MacBLE crash log
 * time: 2026-12-25 14:00:00 +0900
 * app: 0.2.3 (5)
 * device: samsung SM-G930S
 * android: Android 11 (SDK 30)
 *
 * ===== recent log (last 300) =====
 * [13:59:58] HID: ...
 *
 * ===== crash stack =====
 * java.lang.IllegalStateException: ...
 * ```
 */
object CrashReport {
    const val HEADER_TITLE = "MacBLE crash log"
    const val LOG_SECTION = "===== recent log (last 300) ====="
    const val STACK_SECTION = "===== crash stack ====="
    private const val TIME_PREFIX = "time: "

    fun build(throwable: Throwable, recentLogs: List<String>, context: CrashContext): String {
        val sw = StringWriter()
        PrintWriter(sw).use { throwable.printStackTrace(it) }
        val stack = redact(sw.toString().trimEnd())
        val logs = recentLogs.joinToString("\n") { redact(it) }
        return buildString {
            appendLine(HEADER_TITLE)
            appendLine("$TIME_PREFIX${context.time}")
            appendLine("app: ${context.appVersion} (${context.versionCode})")
            appendLine("device: ${context.device}")
            appendLine("android: ${context.android}")
            appendLine()
            appendLine(LOG_SECTION)
            if (logs.isNotEmpty()) appendLine(logs)
            appendLine()
            appendLine(STACK_SECTION)
            appendLine(stack)
        }
    }

    fun formatTime(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(date)

    /** "time: ..." 줄의 값 (등록 일시). */
    fun parseTime(report: String): String? =
        report.lineSequence().firstOrNull { it.startsWith(TIME_PREFIX) }?.removePrefix(TIME_PREFIX)?.trim()

    /** 스택 첫 줄 (예외 클래스: 메시지) — 접힌 카드에 표시할 요약. */
    fun parseException(report: String): String? {
        val lines = report.lines()
        val idx = lines.indexOfFirst { it.trim() == STACK_SECTION }
        if (idx < 0) return null
        return lines.drop(idx + 1).firstOrNull { it.isNotBlank() }?.trim()
    }

    // Slack 토큰 같은 비밀값 패턴. 로그 자체에는 토큰을 찍지 않지만,
    // 사용자가 입력한 텍스트나 예외 메시지에 섞여 들어올 수 있어 파일에 쓰기 전에 한 번 더 가린다.
    private val TOKEN_PATTERNS = listOf(
        Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/-]{6,}") to "\$1***",
        Regex("xapp-[A-Za-z0-9-]{6,}") to "xapp-***",
        Regex("xox[a-z]-[A-Za-z0-9-]{6,}") to "xox?-***",
        Regex("(?i)((?:token|secret|password)\\s*[=:]\\s*)[A-Za-z0-9._~+/-]{6,}") to "\$1***"
    )

    /** Slack 토큰 등 비밀값 패턴을 가린다. */
    fun redact(text: String): String {
        var out = text
        for ((regex, replacement) in TOKEN_PATTERNS) {
            out = regex.replace(out, replacement)
        }
        return out
    }
}
