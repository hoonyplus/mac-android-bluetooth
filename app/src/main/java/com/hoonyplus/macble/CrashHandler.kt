package com.hoonyplus.macble

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.util.Date

/**
 * 크래시 파일(`macble-crash.txt`)을 저장·조회·삭제한다. 항상 1개 파일만 유지(최신 크래시로 덮어씀).
 *
 * 저장 후보(우선순위):
 * 1. `/sdcard/Download/macble-crash.txt` 직접 파일 쓰기 — 외부 저장소 권한이 있으면.
 * 2. MediaStore.Downloads (Android 10+) — 권한 없이 공용 Download 에 `macble-crash.txt` 를 만든다.
 * 3. 앱 내부 저장소 `filesDir/macble-crash.txt`
 * 4. 앱 외부 전용 저장소 `getExternalFilesDir(null)/macble-crash.txt`
 */
class CrashFileStore(private val context: Context) {

    data class CrashFile(val path: String, val text: String, val modified: Long)

    private val fileName = "macble-crash.txt"

    @Suppress("DEPRECATION")
    private fun downloadsFile(): File? = try {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir != null) File(dir, fileName) else null
    } catch (_: Throwable) {
        null
    }

    private fun internalFile(): File = File(context.filesDir, fileName)

    private fun externalFilesFile(): File? = try {
        context.getExternalFilesDir(null)?.let { File(it, fileName) }
    } catch (_: Throwable) {
        null
    }

    /** 크래시 텍스트를 저장하고 성공한 경로를 돌려준다. 모두 실패하면 null. */
    fun save(text: String): String? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return try {
            val f = downloadsFile() ?: throw IOException("no downloads dir")
            writeFile(f, bytes)
            deleteAppPrivateCopies()
            f.absolutePath
        } catch (_: Throwable) {
            saveViaMediaStoreOrFallback(bytes)
        }
    }

    private fun saveViaMediaStoreOrFallback(bytes: ByteArray): String? {
        // Android 10+ : MediaStore.Downloads 로 공용 Download 에 권한 없이 저장
        try {
            writeMediaStore(bytes)
            deleteAppPrivateCopies()
            return "/storage/emulated/0/${Environment.DIRECTORY_DOWNLOADS}/$fileName"
        } catch (_: Throwable) {
        }
        // 앱 내부 저장소
        try {
            writeFile(internalFile(), bytes)
            try {
                externalFilesFile()?.delete()
            } catch (_: Throwable) {
            }
            return internalFile().absolutePath
        } catch (_: Throwable) {
        }
        // 앱 외부 전용 저장소
        try {
            val f = externalFilesFile() ?: throw IOException("no external files dir")
            writeFile(f, bytes)
            return f.absolutePath
        } catch (_: Throwable) {
        }
        return null
    }

    /** 어느 후보든 가장 최근에 저장된 크래시 파일을 읽는다. 없으면 null. */
    fun read(): CrashFile? {
        val candidates = ArrayList<CrashFile>()
        // MediaStore.Downloads (Android 10+)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DATE_MODIFIED),
                    "${MediaStore.Downloads.DISPLAY_NAME}=?",
                    arrayOf(fileName),
                    null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val uri = Uri.withAppendedPath(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0).toString()
                        )
                        val text = try {
                            resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        } catch (_: Throwable) {
                            null
                        }
                        if (!text.isNullOrBlank()) {
                            candidates.add(
                                CrashFile(
                                    "/storage/emulated/0/${Environment.DIRECTORY_DOWNLOADS}/$fileName",
                                    text,
                                    c.getLong(1) * 1000L
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        try {
            downloadsFile()?.let { f ->
                if (f.isFile) {
                    val text = f.readText(Charsets.UTF_8)
                    if (text.isNotBlank()) candidates.add(CrashFile(f.absolutePath, text, f.lastModified()))
                }
            }
        } catch (_: Throwable) {
        }
        try {
            val f = internalFile()
            if (f.isFile) {
                val text = f.readText(Charsets.UTF_8)
                if (text.isNotBlank()) candidates.add(CrashFile(f.absolutePath, text, f.lastModified()))
            }
        } catch (_: Throwable) {
        }
        try {
            externalFilesFile()?.let { f ->
                if (f.isFile) {
                    val text = f.readText(Charsets.UTF_8)
                    if (text.isNotBlank()) candidates.add(CrashFile(f.absolutePath, text, f.lastModified()))
                }
            }
        } catch (_: Throwable) {
        }
        return candidates.maxByOrNull { it.modified }
    }

    /** 모든 후보의 크래시 파일을 지운다(화면의 「지우기」 버튼). */
    fun clear(): Boolean {
        var removed = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                for (uri in findMediaStoreRows()) {
                    try {
                        if (context.contentResolver.delete(uri, null, null) > 0) removed = true
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
        try {
            val f = downloadsFile()
            if (f != null && f.exists() && f.delete()) removed = true
        } catch (_: Throwable) {
        }
        try {
            val f = internalFile()
            if (f.exists() && f.delete()) removed = true
        } catch (_: Throwable) {
        }
        try {
            val f = externalFilesFile()
            if (f != null && f.exists() && f.delete()) removed = true
        } catch (_: Throwable) {
        }
        return removed
    }

    private fun deleteAppPrivateCopies() {
        try {
            internalFile().delete()
        } catch (_: Throwable) {
        }
        try {
            externalFilesFile()?.delete()
        } catch (_: Throwable) {
        }
    }

    private fun writeFile(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun findMediaStoreRows(): List<Uri> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val result = ArrayList<Uri>()
        val resolver = context.contentResolver
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH),
            "${MediaStore.Downloads.DISPLAY_NAME}=?",
            arrayOf(fileName),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val relIdx = c.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                val rel = if (relIdx >= 0) c.getString(relIdx) else null
                if (rel == null || rel.startsWith(Environment.DIRECTORY_DOWNLOADS)) {
                    result.add(
                        Uri.withAppendedPath(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0).toString()
                        )
                    )
                }
            }
        }
        return result
    }

    private fun writeMediaStore(bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("MediaStore.Downloads needs API 29+")
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // 기존 파일이 있으면 지우고 새로 쓴다(최신 크래시 1개만 유지).
        for (uri in findMediaStoreRows()) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert returned null")
        try {
            val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("MediaStore stream null")
            out.use { it.write(bytes) }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
            throw e
        }
    }
}

/**
 * 전역 크래시 캡처.
 * 잡지 못한 예외가 나면 크래시 스택 + 그 시점까지의 LogStore 로그 300줄 + 기본 상황을 파일로 저장한 뒤
 * 기존 핸들러를 호출한다(앱이 죽는 동작은 그대로).
 */
object CrashHandler {

    fun install(context: Context, logs: LogStore) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val store = CrashFileStore(appContext)
                val recent = logs.snapshotLines().ifEmpty { readPersistedLog(appContext) }
                val report = CrashReport.build(throwable, recent, collectContext(appContext))
                store.save(report)
            } catch (_: Throwable) {
                // 크래시 처리 중의 오류가 원래 크래시 처리를 막지 않게 한다.
            }
            try {
                previous?.uncaughtException(thread, throwable)
            } catch (_: Throwable) {
            }
        }
    }

    /** v0.3.3: 날짜별 파일(`logs/YYYY-MM-DD.log`, 최신 우선)에서 최근 300줄을 읽는다. 없으면 구형 단일 파일 폴백. */
    private fun readPersistedLog(context: Context): List<String> {
        return try {
            val logsDir = File(context.filesDir, "logs")
            val dayFiles = logsDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".log") }
                ?.sortedByDescending { it.name }
                ?: emptyList()
            if (dayFiles.isNotEmpty()) {
                val lines = ArrayList<String>()
                for (f in dayFiles) {
                    if (lines.size >= LogStore.MAX_ENTRIES) break
                    lines.addAll(0, f.readLines(Charsets.UTF_8))
                }
                return lines.takeLast(LogStore.MAX_ENTRIES)
            }
            val legacy = File(context.filesDir, "macble-log.txt")
            if (legacy.isFile) legacy.readLines(Charsets.UTF_8).takeLast(LogStore.MAX_ENTRIES) else emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun collectContext(context: Context): CrashContext {
        var versionName = "?"
        var versionCode = 0L
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            versionName = info.versionName ?: "?"
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (_: Throwable) {
        }
        val device = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { !it.isNullOrBlank() }
            .joinToString(" ")
            .trim()
            .ifEmpty { "unknown" }
        val android = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        return CrashContext(
            time = CrashReport.formatTime(Date()),
            appVersion = versionName,
            versionCode = versionCode,
            device = device,
            android = android
        )
    }
}
