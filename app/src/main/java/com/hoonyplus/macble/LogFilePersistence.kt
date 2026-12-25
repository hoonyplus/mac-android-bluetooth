package com.hoonyplus.macble

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 최근 로그(300줄)를 파일(`filesDir/macble-log.txt`)에 영속화한다.
 * add 마다 디스크에 쓰지 않고, 최소 [minIntervalMs] 간격으로 합쳐 백그라운드 스레드에서 저장한다.
 * 저장 실패는 앱 동작에 영향을 주지 않는다.
 */
class LogFilePersistence(
    private val file: File,
    private val minIntervalMs: Long = 500L
) : LogStore.Persistence {

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "macble-log-save").apply { isDaemon = true }
    }
    private val latest = AtomicReference<List<String>>(emptyList())
    private val lock = Any()
    private var scheduled = false
    private var lastSaveAt = 0L

    override fun loadLines(): List<String> = try {
        if (file.exists()) file.readLines(Charsets.UTF_8) else emptyList()
    } catch (_: Throwable) {
        emptyList()
    }

    override fun requestSave(lines: List<String>) {
        latest.set(lines)
        synchronized(lock) {
            if (scheduled) return
            scheduled = true
            val now = System.currentTimeMillis()
            val delay = if (lastSaveAt == 0L) 0L
            else (lastSaveAt + minIntervalMs - now).coerceAtLeast(0L)
            try {
                executor.schedule({ saveNow() }, delay, TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
                scheduled = false
            }
        }
    }

    override fun flush() {
        saveNow()
    }

    private fun saveNow() {
        synchronized(lock) { scheduled = false }
        val lines = latest.get()
        try {
            lastSaveAt = System.currentTimeMillis()
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            val body = if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n"
            tmp.writeText(body, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(body, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {
            // 무시: 로그 영속화 실패로 앱이 죽으면 안 된다.
        }
    }
}
