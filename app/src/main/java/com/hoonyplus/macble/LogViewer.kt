package com.hoonyplus.macble

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * v0.3.3: 접힘형 계층 로그 뷰어.
 *
 * - **오늘 로그 (N건)** — 기본 접힘. 펼치면 시간대별(`22시 (N건)`, `21시 (N건)`, … 최신 시간대 우선)
 *   아코디언만 보이고, 클릭한 시간대의 로그만 펼쳐진다. 로그가 없는 시간대는 표시하지 않는다.
 * - **과거 로그 조회** — 기본 접힘. 펼치면 월별(`2026-12`) → 날짜별(`2026-12-27`, … 최신 우선)
 *   → 시간대별 아코디언. 날짜 로그는 펼칠 때 파일(`logs/YYYY-MM-DD.log`)에서 읽는다.
 * - 오늘 `복사` / `오늘 지우기`, 과거 `전체 지우기`, 날짜별 `복사` / `이 날 지우기`.
 */
class LogViewerState {
    /** 오늘 로그 섹션 펼침 여부(기본 접힘). */
    var todayExpanded by mutableStateOf(false)

    /** 오늘 로그에서 펼쳐진 시간대(시). */
    var openHours by mutableStateOf(setOf<Int>())

    /** 과거 로그 조회 섹션 펼침 여부(기본 접힘). */
    var pastExpanded by mutableStateOf(false)

    /** 펼쳐진 월(`2026-12`). */
    var openMonths by mutableStateOf(setOf<String>())

    /** 펼쳐진 날짜(`2026-12-27`). */
    var openDates by mutableStateOf(setOf<String>())

    /** 과거 로그에서 펼쳐진 시간대 키(`날짜#시`). */
    var openPastHours by mutableStateOf(setOf<String>())

    /** 날짜별로 불러온 과거 로그 캐시. */
    var dayLogs by mutableStateOf<Map<String, List<LogEntry>>>(emptyMap())

    /** 과거 날짜별 줄 수. */
    var dayCounts by mutableStateOf<Map<String, Int>>(emptyMap())

    /** 복사·지우기 안내 한 줄. */
    var notice by mutableStateOf("")
}

@Composable
fun LogViewerSection(
    store: LogStore,
    logs: List<LogEntry>,
    pastDates: List<String>,
    state: LogViewerState = remember { LogViewerState() }
) {
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(state.notice) {
        if (state.notice.isNotEmpty()) {
            delay(2500)
            state.notice = ""
        }
    }

    // 과거 로그를 펼치면 날짜별 줄 수를 백그라운드에서 읽는다(날짜 목록이 바뀌면 다시 계산).
    LaunchedEffect(state.pastExpanded, pastDates) {
        if (state.pastExpanded) {
            state.dayCounts = withContext(Dispatchers.IO) { store.dayCounts() }
        }
    }

    val todayHours = remember(logs) { LogGrouping.groupByHour(logs) }
    val pastMonths = remember(pastDates) { LogGrouping.groupDatesByMonth(pastDates) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {

        // ── 오늘 로그 ───────────────────────────────────────────────
        AccordionHeader(
            text = "오늘 로그 (${logs.size}건)",
            expanded = state.todayExpanded,
            titleStyle = true,
            onClick = { state.todayExpanded = !state.todayExpanded }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(
                onClick = {
                    val text = logs.joinToString("\n") { LogStore.formatLine(it) }
                    clipboard.setText(AnnotatedString(text))
                    state.notice = "오늘 로그 ${logs.size}줄 복사됨"
                },
                enabled = logs.isNotEmpty()
            ) { Text("복사") }
            TextButton(
                onClick = {
                    store.clearToday()
                    state.openHours = emptySet()
                    state.notice = "오늘 로그를 지웠습니다"
                },
                enabled = logs.isNotEmpty()
            ) { Text("오늘 지우기") }
        }

        if (state.todayExpanded) {
            if (logs.isEmpty()) {
                Text("오늘 기록이 없습니다.", style = MaterialTheme.typography.bodySmall)
            } else {
                todayHours.forEach { group ->
                    val open = group.hour in state.openHours
                    AccordionHeader(
                        text = "${group.label} (${group.count}건)",
                        expanded = open,
                        indent = 1,
                        onClick = {
                            state.openHours = if (open) state.openHours - group.hour else state.openHours + group.hour
                        }
                    )
                    if (open) {
                        group.entries.forEach { entry -> LogEntryRow(entry) }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // ── 과거 로그 조회 ──────────────────────────────────────────
        AccordionHeader(
            text = "과거 로그 조회 (${pastDates.size}일)",
            expanded = state.pastExpanded,
            titleStyle = true,
            onClick = { state.pastExpanded = !state.pastExpanded }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(
                onClick = {
                    store.clearAll()
                    state.openHours = emptySet()
                    state.openMonths = emptySet()
                    state.openDates = emptySet()
                    state.openPastHours = emptySet()
                    state.dayLogs = emptyMap()
                    state.dayCounts = emptyMap()
                    state.notice = "모든 로그를 지웠습니다"
                },
                enabled = logs.isNotEmpty() || pastDates.isNotEmpty()
            ) { Text("전체 지우기") }
        }

        if (state.pastExpanded) {
            if (pastDates.isEmpty()) {
                Text("과거 로그가 없습니다.", style = MaterialTheme.typography.bodySmall)
            } else {
                pastMonths.forEach { month ->
                    val monthOpen = month.month in state.openMonths
                    val monthCount = month.dates.sumOf { state.dayCounts[it] ?: 0 }
                    AccordionHeader(
                        text = if (monthCount > 0) "${month.month} (${monthCount}건)" else month.month,
                        expanded = monthOpen,
                        indent = 1,
                        onClick = {
                            state.openMonths =
                                if (monthOpen) state.openMonths - month.month else state.openMonths + month.month
                        }
                    )
                    if (monthOpen) {
                        month.dates.forEach { date ->
                            val dateOpen = date in state.openDates
                            val count = state.dayCounts[date]
                            AccordionHeader(
                                text = if (count != null) "$date (${count}건)" else date,
                                expanded = dateOpen,
                                indent = 2,
                                onClick = {
                                    state.openDates = if (dateOpen) state.openDates - date else state.openDates + date
                                }
                            )
                            if (dateOpen) {
                                PastDayBody(date = date, store = store, state = state)
                            }
                        }
                    }
                }
            }
        }

        if (state.notice.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                state.notice,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF1B8A3A)
            )
        }
    }
}

@Composable
private fun PastDayBody(
    date: String,
    store: LogStore,
    state: LogViewerState
) {
    val clipboard = LocalClipboardManager.current
    val entries = state.dayLogs[date]

    // 펼칠 때 파일에서 읽는다(IO). 이미 불러온 날짜는 캐시 재사용.
    LaunchedEffect(date) {
        if (state.dayLogs[date] == null) {
            val loaded = withContext(Dispatchers.IO) { store.loadDay(date) }
            state.dayLogs = state.dayLogs + (date to loaded)
        }
    }

    Row(
        modifier = Modifier.padding(start = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(
            onClick = {
                val list = state.dayLogs[date] ?: emptyList()
                clipboard.setText(AnnotatedString(list.joinToString("\n") { LogStore.formatLine(it) }))
                state.notice = "$date 로그 ${list.size}줄 복사됨"
            },
            enabled = !entries.isNullOrEmpty()
        ) { Text("복사") }
        TextButton(
            onClick = {
                store.clearDay(date)
                state.dayLogs = state.dayLogs - date
                state.openDates = state.openDates - date
                state.notice = "$date 로그를 지웠습니다"
            }
        ) { Text("이 날 지우기") }
    }

    if (entries == null) {
        Text(
            "불러오는 중…",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 28.dp)
        )
        return
    }
    if (entries.isEmpty()) {
        Text(
            "기록이 없습니다.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 28.dp)
        )
        return
    }

    LogGrouping.groupByHour(entries).forEach { group ->
        val key = "$date#${group.hour}"
        val open = key in state.openPastHours
        AccordionHeader(
            text = "${group.label} (${group.count}건)",
            expanded = open,
            indent = 3,
            onClick = {
                state.openPastHours = if (open) state.openPastHours - key else state.openPastHours + key
            }
        )
        if (open) {
            group.entries.forEach { entry -> LogEntryRow(entry, indent = 2) }
        }
    }
}

@Composable
private fun AccordionHeader(
    text: String,
    expanded: Boolean,
    onClick: () -> Unit,
    titleStyle: Boolean = false,
    indent: Int = 0
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = (indent * 12).dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (expanded) "▾ " else "▸ ",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray
        )
        Text(
            text = text,
            style = if (titleStyle) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            fontWeight = if (titleStyle) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun LogEntryRow(entry: LogEntry, indent: Int = 0) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (indent * 8).dp, top = 1.dp, bottom = 1.dp)
    ) {
        Text("[${entry.time}] ", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        Text(
            "${entry.source}: ",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = sourceColor(entry.source)
        )
        Text(entry.text, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun sourceColor(source: String): Color = when (source) {
    "HID" -> Color(0xFF1E64C8)
    "BLE" -> Color(0xFF00796B)
    "Slack" -> Color(0xFF1B8A3A)
    "수동" -> Color(0xFF7B3FA0)
    else -> Color.Gray
}
