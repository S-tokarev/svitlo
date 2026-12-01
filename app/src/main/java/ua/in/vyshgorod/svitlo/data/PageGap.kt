package ua.`in`.vyshgorod.svitlo.data

import org.json.JSONObject
import java.io.File

/**
 * vyshgorod.in.ua and alerts.energy are asked at most once an hour.
 * The stamp is stored on disk so a new process does not ask again.
 */
internal object PageGap {
    const val INTERVAL_MS = 60L * 60L * 1000L
    const val VYSHGOROD = "vyshgorod"

    private const val FILE_NAME = "html-page-gap.json"
    private val lock = Any()
    private val memory = HashMap<String, Long>()

    fun alerts(slug: String) = "alerts-page:$slug"

    /** True only when this call is the one that may open the page. */
    fun tryAcquire(directory: File?, key: String, now: Long): Boolean {
        synchronized(lock) {
            if (now - last(directory, key) < INTERVAL_MS) return false
            val stamped = read(directory)
            stamped[key] = now
            memory[token(directory, key)] = now
            write(directory, stamped)
            return true
        }
    }

    private fun last(directory: File?, key: String): Long {
        return maxOf(memory[token(directory, key)] ?: 0L, read(directory)[key] ?: 0L)
    }

    private fun token(directory: File?, key: String) = (directory?.absolutePath ?: "") + "|" + key

    private fun read(directory: File?): MutableMap<String, Long> {
        val file = directory?.let { File(it, FILE_NAME) } ?: return mutableMapOf()
        if (!file.isFile) return mutableMapOf()
        return runCatching {
            val json = JSONObject(file.readText())
            val map = mutableMapOf<String, Long>()
            json.keys().forEach { name -> map[name] = json.getLong(name) }
            map
        }.getOrElse { mutableMapOf() }
    }

    private fun write(directory: File?, values: Map<String, Long>) {
        val dir = directory ?: return
        runCatching {
            dir.mkdirs()
            val json = JSONObject()
            values.forEach { (name, at) -> json.put(name, at) }
            File(dir, FILE_NAME).writeText(json.toString())
        }
    }
}
