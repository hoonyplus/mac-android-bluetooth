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

/** 앱 화면의 로그 목록(최근 300줄). 토큰 같은 비밀값은 여기에 넣지 않는다. */
class LogStore {
    private val counter = AtomicLong(0)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs = _logs.asStateFlow()

    fun add(source: String, text: String) {
        val time = synchronized(timeFormat) { timeFormat.format(Date()) }
        val entry = LogEntry(counter.incrementAndGet(), time, source, text)
        _logs.update { current -> (current + entry).takeLast(MAX_ENTRIES) }
    }

    companion object {
        private const val MAX_ENTRIES = 300
    }
}
