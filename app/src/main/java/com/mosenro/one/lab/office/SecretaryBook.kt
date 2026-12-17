package com.mosenro.one.lab.office

import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.integration.projectionDigest
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Personal entries never join a transferable layout, a company task, or an assistant prompt. */
internal data class PersonalEntry(
    val id: String, val text: String, val date: LocalDate?, val finished: Boolean = false,
    val at: LocalTime? = null, val sourceKey: String? = null,
) {
    init {
        require(UUID.fromString(id).toString() == id && text.isNotBlank())
        require(date != null || (!finished && at == null))
        require(at == null || (at.second == 0 && at.nano == 0))
        require(sourceKey == null || sourcePattern.matches(sourceKey))
    }

    fun due(today: LocalDate, overdue: Boolean) =
        !finished && date != null && if (overdue) date < today else date == today

    fun dueSoon(now: LocalDateTime): Boolean =
        !finished && date != null && at != null && date >= now.toLocalDate() &&
            !date.atTime(at).isAfter(now.plusMinutes(30))

    fun json() = JSONObject().put("id", id).put("text", text)
        .put("date", date?.toString() ?: JSONObject.NULL).put("finished", finished)
        .put("at", at?.toString()).put("sourceKey", sourceKey)

    companion object {
        private val sourcePattern = Regex("[0-9a-f]{64}")
        private val timePattern = Regex("([0-9]{1,2})[:：]([0-9]{2})")
        fun parseTime(value: String): LocalTime? {
            val (h, m) = timePattern.matchEntire(value.trim())?.destructured ?: return null
            return runCatching { LocalTime.of(h.toInt(), m.toInt()) }.getOrNull()
        }

        fun parseDate(value: String): LocalDate? = runCatching {
            LocalDate.parse(value.trim()).takeIf { it.year in 1..9999 }
        }.getOrNull()

        fun read(item: JSONObject) = PersonalEntry(item.getString("id"), item.getString("text"),
            if (item.get("date") == JSONObject.NULL) null else requireNotNull(parseDate(item.getString("date"))),
            item.getBoolean("finished"),
            if (item.has("at")) requireNotNull(parseTime(item.getString("at"))) else null,
            if (item.has("sourceKey")) item.getString("sourceKey") else null)
    }
}

internal enum class AgendaFilter(val title: String) {
    ALL("全部"), TODAY("今日"), EARLIER("遗留"), TOMORROW("明天"), DONE("已完成")
}

internal data class PersonalAgenda(val entries: List<PersonalEntry> = emptyList()) {
    init { require(entries.distinctBy { it.id }.size == entries.size) }

    fun add(text: String, date: LocalDate?, at: LocalTime? = null, sourceKey: String? = null) =
        PersonalAgenda(listOf(PersonalEntry(UUID.randomUUID().toString(), text.trim(), date,
            at = at, sourceKey = sourceKey)) + entries)

    fun filtered(filter: AgendaFilter, today: LocalDate): List<PersonalEntry> = entries.filter {
        when (filter) {
            AgendaFilter.ALL -> it.date != null
            AgendaFilter.DONE -> it.finished
            AgendaFilter.TODAY -> it.due(today, false)
            AgendaFilter.EARLIER -> it.due(today, true)
            AgendaFilter.TOMORROW -> it.due(today.plusDays(1), false)
        }
    }.sortedWith(compareBy<PersonalEntry> { it.finished }.thenBy { it.date }.thenBy { it.at ?: LocalTime.MAX })

    // A date without an explicit time never becomes a midnight alarm.
    fun alert(now: LocalDateTime): String {
        val timed = entries.filter { it.dueSoon(now) }
        if (timed.isEmpty()) return ""
        val reached = timed.count { !it.date!!.atTime(it.at!!).isAfter(now) }
        return listOfNotNull(
            if (reached > 0) "到点 $reached 项" else null,
            if (timed.size > reached) "30 分钟内 ${timed.size - reached} 项" else null
        ).joinToString(" · ", prefix = "本机 · ")
    }

    fun update(entry: PersonalEntry): PersonalAgenda {
        require(entries.any { it.id == entry.id })
        return PersonalAgenda(entries.map { if (it.id == entry.id) entry else it })
    }

    fun encode() = JSONArray().apply { entries.forEach { put(it.json()) } }.toString()

    companion object {
        fun decode(json: String): PersonalAgenda {
            val array = JSONArray(json)
            return PersonalAgenda(List(array.length()) { PersonalEntry.read(array.getJSONObject(it)) })
        }
    }
}

internal fun agendaKey(workspace: String, profile: String, endpoint: String) =
    projectionDigest("agenda-v1", workspace, profile, endpoint)

/** First observation is historical. Missing ids on a partial refresh never reset the baseline. */
internal data class InboxDelta(val known: Set<String>, val added: Set<String>) {
    // A repeated poll must not clear an unacknowledged delivery in this session.
    fun pending(previous: Set<String>, current: Set<String>) = (previous + added).intersect(current)

    companion object {
        fun observe(previous: Set<String>?, incoming: Set<String>) = InboxDelta(
            previous.orEmpty() + incoming, if (previous == null) emptySet() else incoming - previous,
        )
    }
}

/** A reminder belongs to the current login. Only the source hash goes to disk. */
internal data class InboxSession(val source: String, val epoch: Int)

internal class SecretaryBook(private val dir: File) {
    private val lock = Mutex()
    private var owner by mutableStateOf<String?>(null)
    private var journal by mutableStateOf<PersonalAgenda?>(null)
    var error by mutableStateOf<String?>(null)
        private set

    private var receipt by mutableStateOf<Pair<InboxSession, Set<String>>?>(null)
    fun agenda(key: String): PersonalAgenda? = journal.takeIf { owner == key }
    fun fresh(source: InboxSession): Set<String> = receipt?.takeIf { it.first == source }?.second.orEmpty()

    // No-backup directory. Opaque filenames and event keys contain no endpoint, title or event body.
    private fun read(name: String): String? {
        val file = AtomicFile(File(dir, name))
        if (!file.baseFile.exists() && !File(dir, "$name.bak").exists()) return null
        return file.readFully().toString(Charsets.UTF_8)
    }

    private fun write(name: String, text: String) {
        val file = AtomicFile(File(dir, name))
        val output = file.startWrite()
        try {
            output.write(text.toByteArray())
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        check(read(name) == text)
    }

    suspend fun activate(key: String) = lock.withLock {
        if (owner == key && journal != null) return@withLock
        owner = key
        journal = null
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { read("agenda-$key.json")?.let(PersonalAgenda::decode) ?: PersonalAgenda() }
        }
        journal = result.getOrNull()
        if (result.isFailure) error = "本机记录读取失败，原文件已保留。"
    }

    suspend fun save(key: String, before: PersonalAgenda, after: PersonalAgenda): Boolean = lock.withLock {
        if (owner != key || journal !== before) return@withLock false
        // Finish a confirmed edit even when the menu closes during the atomic write.
        withContext(NonCancellable) {
            val result = withContext(Dispatchers.IO) { runCatching { write("agenda-$key.json", after.encode()) } }
            if (result.isSuccess) journal = after
            error = if (result.isSuccess) null else "没有保存成功，请保留输入并重试。"
            result.isSuccess
        }
    }

    suspend fun observe(source: InboxSession?, ids: Set<String>) = lock.withLock {
        if (source == null) {
            receipt = null
            return@withLock
        }
        val delta = withContext(Dispatchers.IO) {
            runCatching {
                val name = "inbox-${source.source}.json"
                val previous = read(name)?.let { raw ->
                    val array = JSONArray(raw)
                    List(array.length()) { array.getString(it) }.toSet()
                }
                InboxDelta.observe(previous, ids).also {
                    if (it.known != previous) write(name, JSONArray(it.known.toList()).toString())
                }
            }.getOrNull()
        }
        // A failed baseline read must never turn all historical events into fresh deliveries.
        receipt = source to delta?.pending(fresh(source), ids).orEmpty()
    }
}
