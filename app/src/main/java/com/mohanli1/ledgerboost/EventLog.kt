package com.mohanli1.ledgerboost

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 事件日志：内存里保留最近条目，同时落盘到 filesDir/events.log。
 * 自动清理 7 天之前的记录，重启 / 进程被杀后仍可查看。
 */
object EventLog {

    private const val TAG = "LedgerBoost"
    private const val FILE_NAME = "events.log"
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_ENTRIES = 3000

    private data class Entry(val time: Long, val text: String)

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val lock = Any()
    private val entries = ArrayDeque<Entry>()

    private var appCtx: Context? = null
    private var loaded = false

    fun init(context: Context) {
        synchronized(lock) {
            appCtx = context.applicationContext
            ensureLoaded()
        }
    }

    fun add(msg: String) {
        synchronized(lock) {
            ensureLoaded()
            val now = System.currentTimeMillis()
            prune(now)
            val entry = Entry(now, msg)
            entries.addLast(entry)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
            appendToFile(entry)
        }
        Log.i(TAG, msg)
    }

    /** 返回按时间正序排列的日志行（格式：MM-dd HH:mm:ss  msg） */
    fun recent(): List<String> {
        synchronized(lock) {
            ensureLoaded()
            if (prune(System.currentTimeMillis())) persistAll()
            return entries.map { format(it) }
        }
    }

    /** 清空日志 */
    fun clear() {
        synchronized(lock) {
            ensureLoaded()
            entries.clear()
            logFile()?.let {
                try {
                    it.writeText("")
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun format(e: Entry) = "${timeFmt.format(Date(e.time))}  ${e.text}"

    private fun logFile(): File? = appCtx?.let { File(it.filesDir, FILE_NAME) }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val file = logFile() ?: return
        try {
            if (!file.exists()) return
            val now = System.currentTimeMillis()
            var dropped = false
            file.forEachLine { line ->
                val idx = line.indexOf('\t')
                if (idx <= 0) return@forEachLine
                val time = line.substring(0, idx).toLongOrNull() ?: return@forEachLine
                if (now - time > KEEP_MS) {
                    dropped = true
                    return@forEachLine
                }
                entries.addLast(Entry(time, line.substring(idx + 1)))
            }
            while (entries.size > MAX_ENTRIES) {
                entries.removeFirst()
                dropped = true
            }
            if (dropped) persistAll()
        } catch (e: Exception) {
            Log.w(TAG, "读取日志失败: ${e.message}")
        }
    }

    /** 丢弃超过 7 天的条目，返回是否发生了删除 */
    private fun prune(now: Long): Boolean {
        var changed = false
        while (entries.isNotEmpty() && now - entries.first().time > KEEP_MS) {
            entries.removeFirst()
            changed = true
        }
        return changed
    }

    private fun appendToFile(entry: Entry) {
        val file = logFile() ?: return
        try {
            file.appendText("${entry.time}\t${entry.text}\n")
        } catch (e: Exception) {
            Log.w(TAG, "写入日志失败: ${e.message}")
        }
    }

    private fun persistAll() {
        val file = logFile() ?: return
        try {
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.bufferedWriter().use { w ->
                entries.forEach { w.write("${it.time}\t${it.text}\n") }
            }
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "整理日志失败: ${e.message}")
        }
    }
}
