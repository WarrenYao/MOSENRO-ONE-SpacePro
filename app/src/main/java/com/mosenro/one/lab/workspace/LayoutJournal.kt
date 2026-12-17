package com.mosenro.one.lab.workspace

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.security.MessageDigest

internal const val WINDOWS_FILE = "pico_002_workspace"
internal const val OBJECTS_FILE = "mos_one_object_layout"

internal fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** The RC4 preference file stays authoritative. The second XML is local only.
 * Always prefer a parseable primary, including a newer commit interrupted before mirroring.
 * Quarantine is separate from undo, is never exported, and never replaces a good copy. */
internal class LayoutJournal(
    private val primary: SharedPreferences,
    private val mirror: SharedPreferences,
    private val notice: (String) -> Unit,
) {
    private val protectedKeys = mutableSetOf<String>()

    fun keys(): Set<String> = primary.all.keys + mirror.all.keys.filterNot { it.startsWith("damaged:") }

    fun canImport(key: String) = writable && key !in primary.all && key !in mirror.all

    fun <T : Any> read(key: String, decode: (String) -> T): T? =
        read(key, decode, { true }, { _, _ -> false })

    /** An incomplete undo history must not roll back a healthy current layout. */
    fun <T : Any> read(
        key: String, decode: (String) -> T, complete: (T) -> Boolean, sameState: (T, T) -> Boolean,
    ): T? {
        val raw = primary.all[key]
        val shadow = mirror.all[key]
        val backup = shadow as? String
        val current = (raw as? String)?.let { parse(it, decode) }
        if (current != null && complete(current)) {
            if (raw != backup) mirror.edit().putString(key, raw).apply()
            return current
        }
        if (raw == null && shadow == null) return null
        val recovered = backup?.let { parse(it, decode) }
        val damaged = listOfNotNull(raw, shadow.takeIf { recovered == null || !complete(recovered) })
        if (damaged.isNotEmpty() && !mirror.edit().apply {
                for (entry in damaged) {
                    val text = entry.toString()
                    putString("damaged:$key:" + digest(text), text)
                }
            }.commit()) {
            protectedKeys += key
            notice("不能保留受损记录，已保护原件。请检查存储空间后重试。")
        }
        if (current != null && (recovered == null || !complete(recovered) || !sameState(current, recovered))) {
            if (key !in protectedKeys) notice("已保留当前布局，部分撤销或重做记录受损。原件已留存。")
            return current
        }
        if (recovered != null) {
            if (writable && key !in protectedKeys && primary.edit().putString(key, backup).commit()) {
                notice(if (complete(recovered)) "已从本机副本恢复布局，请核对。"
                    else "已从本机副本恢复布局，部分历史受损。原件已留存。")
            } else notice("正在使用本机布局副本，修复未写入。")
            return recovered
        }
        if (key !in protectedKeys) notice("布局无法读取，原件已留存。请检查其他命名布局。")
        return null
    }

    private fun <T> parse(raw: String, decode: (String) -> T): T? =
        try { decode(raw) } catch (_: Exception) { null } // Never log payloads from parser errors.

    fun save(vararg changes: Pair<String, String>): Boolean {
        if (!writable || changes.any { it.first in protectedKeys }) return false
        val old = primary.all
        if (!primary.edit().apply { changes.forEach { (key, value) -> putString(key, value) } }.commit()) {
            // commit() changes SharedPreferences' in-memory map even on disk failure.
            primary.edit().apply {
                for ((key, _) in changes) putString(key, old[key] as? String)
            }.apply()
            notice("布局未保存，请检查存储空间后重试。")
            return false
        }
        mirror.edit().apply { changes.forEach { (key, value) -> putString(key, value) } }.apply()
        return true
    }

    companion object {
        fun open(context: Context, file: String, notice: (String) -> Unit): LayoutJournal {
            val main = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            val journal = LayoutJournal(main, context.getSharedPreferences("${file}_local_copy", Context.MODE_PRIVATE), notice)
            // Android may return an empty map if parsing an entire XML failed.
            // Preserve that file before writing any recovered record back.
            val xml = File(context.dataDir, "shared_prefs/$file.xml")
            if (main.all.isEmpty() && xml.isFile) {
                try {
                    val destination = File(context.noBackupFilesDir, "$file-${digest(xml.readText())}.xml")
                    if (!destination.exists()) xml.copyTo(destination)
                    if (xml.length() != destination.length()) throw java.io.IOException()
                    notice("原布局文件为空或受损，已留存本机副本。")
                } catch (_: java.io.IOException) {
                    journal.writable = false
                    notice("受损文件无法留存，暂停写入该布局。请检查存储空间。")
                }
            }
            return journal
        }
    }

    var writable = true
        private set
}
