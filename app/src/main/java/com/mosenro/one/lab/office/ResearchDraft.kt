package com.mosenro.one.lab.office

import android.util.AtomicFile
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.integration.*
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun draftId(vararg fields: String): String =
    MessageDigest.getInstance("SHA-256").digest(fields.joinToString("\u0000").toByteArray())
        .joinToString("") { "%02x".format(it) }

internal data class LocalDraft(val observation: String, val question: String, val request: String) {
    fun json() = JSONObject().put("selection", observation).put("question", question).put("request", request)

    companion object {
        fun decode(raw: String) = JSONObject(raw).let {
            LocalDraft(it.getString("selection"), it.getString("question"), UUID.fromString(it.getString("request")).toString())
        }
    }
}

// The source document and enterprise address are never copied to disk. Draft text is device-local.
internal class DraftBook(private val dir: File) {
    var edit by mutableStateOf<BridgeResource?>(null)
    var owner by mutableStateOf("")
    private fun file(key: String) = AtomicFile(File(dir, "research-$key.json"))

    @Synchronized fun read(key: String): LocalDraft? = try {
        LocalDraft.decode(file(key).readFully().toString(Charsets.UTF_8))
    } catch (_: FileNotFoundException) { null }

    @Synchronized fun save(key: String, draft: LocalDraft) {
        val target = file(key)
        val stream = target.startWrite()
        try {
            stream.write(draft.json().toString().toByteArray())
            target.finishWrite(stream)
            check(read(key) == draft)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }
}

internal fun startResearchDraft(store: WorkspaceStore, resource: BridgeResource) {
    val issuer = store.enterprise.access?.issuer ?: return
    if (resource.scope != "kotler" || store.enterprise.catalog?.allows(resource) != true) return
    store.office.drafts.owner = draftId(store.workspaceId, issuer)
    store.office.drafts.edit = resource
}

@Composable
internal fun ResearchDraft(store: WorkspaceStore) {
    val sync = store.enterprise
    val book = store.office.drafts
    val source = book.edit ?: return
    val issuer = sync.access?.issuer ?: return
    val workspace = store.workspaceId
    if (book.owner != draftId(workspace, issuer) || sync.catalog?.allows(source) != true) return
    val record = store.readonly.official(issuer, source)
    val scope = rememberCoroutineScope()
    OfficeCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("科研委托 · 仅本机草稿", style = PicoTheme.typography.titleMedium)
            SmallButton("收起草稿") { book.edit = null }
        }
        Text("${source.title}  ·  v${source.version}  ·  ${sync.freshnessLabel}")
        if (record == null) {
            SmallButton("读取委托来源", !sync.busy) {
                scope.launch { sync.readOfficial(source, { store.workspaceId == workspace }) }
            }
            return@OfficeCard
        }
        val key = draftId(workspace, issuer, source.module, source.id, source.version, source.digest)
        key(key, sync.authEpoch) {
            DraftEditor(store, source, record, key, workspace, issuer)
        }
    }
}

@Composable
private fun DraftEditor(
    store: WorkspaceStore, source: BridgeResource, record: com.mosenro.one.lab.integration.AssetRecord,
    key: String, workspace: String, issuer: String,
) {
    val sync = store.enterprise
    val book = store.office.drafts
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    var entries by remember { mutableStateOf<List<String>>(emptyList()) }
    var saved by remember { mutableStateOf<LocalDraft?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var question by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("正在核对来源") }
    var confirm by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<BridgeResource?>(null) }
    LaunchedEffect(key) {
        try {
            val (paragraphs, draft) = withContext(Dispatchers.IO) {
                parseReport(record.content).filter { it.node is org.commonmark.node.Paragraph }
                    .map { it.node.readingText().trim() }.filter(String::isNotBlank) to book.read(key)
            }
            val selected = if (draft == null) 0 else paragraphs.indexOfFirst { draftId(it) == draft.observation }
            check(selected >= 0 && paragraphs.isNotEmpty())
            saved = draft
            index = selected
            question = draft?.question.orEmpty()
            entries = paragraphs
            notice = if (draft == null) "选择原文中的观察，填写研究问题。" else "已恢复本机草稿"
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "草稿或来源暂不可读。已保留原文件。" }
        finally { busy = false }
    }
    Text(notice)
    if (entries.isEmpty()) return
    val chosen = entries[index]
    val fingerprint = remember(chosen) { draftId(chosen) }
    val current = saved?.takeIf { it.question == question.trim() && it.observation == fingerprint }
    fun changed() { confirm = false; task = null; result = null; notice = "修改仅在本机，请保存草稿。" }
    ChoiceStrip {
        Text("原文段落 ${index+1} / ${entries.size}")
        SmallButton("上一段", !busy && index > 0) { index--; changed() }
        SmallButton("下一段", !busy && index < entries.lastIndex) { index++; changed() }
    }
    Text(chosen, style = PicoTheme.typography.bodyLargeMultiline)
    Text("要交给科研团队的问题")
    TextField(value = question, onValueChange = { if (!busy) { question = it; changed() } },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "科研问题" }, singleLine = false)
    SmallButton("保存本机草稿", question.isNotBlank() && !busy) {
        val draft = current ?: LocalDraft(fingerprint, question.trim(), UUID.randomUUID().toString())
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { book.save(key, draft) }
                saved = draft
                notice = "已保存在本机，未提交企业任务"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "未能保存，请检查本机存储后重试。" }
            finally { busy = false }
        }
    }
    val lab = officeAiAvailable && source.isolated && record.simulated && issuer == LAB_ORIGIN &&
        sync.access?.isolated == true && source.id == "LAB-REPORT-001"
    if (!lab) {
        Text("企业接口仅授权读取。正式委托尚未提交。")
        return
    }
    Text("隔离演练 · 使用测试报告与测试问题，不调用生产 Office。")
    if (current == null) return
    val reader = sync.access
    val epoch = sync.authEpoch
    val id = task
    fun stillGranted() = store.workspaceId == workspace && reader != null && reader === sync.access && reader.isActive &&
        sync.authEpoch == epoch && sync.catalog?.allows(source) == true
    fun valid() = stillGranted() && sync.directoryCurrent
    if (!confirm && id == null) SmallButton("预览隔离委托", !busy && valid()) { confirm = true }
    else if (result == null) ChoiceStrip {
        if (id == null) SmallButton("取消提交", !busy) { confirm = false }
        SmallButton(if (id == null) "确认提交隔离任务" else "查询隔离进度", !busy && valid()) {
            busy = true
            scope.launch {
                try {
                    val request = current.json().put("source", source.id).put("version", source.version)
                    val reply = if (id == null) labExchange("request", request)
                        else labExchange("progress", JSONObject().put("task", id).put("request", current.request))
                    if (!valid()) return@launch
                    val taskId = reply.getString("task")
                    require(taskId.startsWith("LAB-") && (id == null || taskId == id) &&
                        reply.getString("request") == current.request)
                    task = taskId
                    notice = "隔离任务 $taskId · ${reply.getString("state")}"
                    if (reply.has("report")) {
                        val resource = sync.catalog?.resources?.singleOrNull {
                            it.isolated && it.scope in setOf("baw","kotler") && it.id == reply.getString("report") &&
                                it.version == reply.getString("version")
                        }
                        if (resource == null) notice += " · 结果未授权，请同步目录"
                        else { result = resource; notice += " · 隔离事件 ${reply.getString("event")}" }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { notice = "隔离任务连接中断或应答无效。使用原草稿重试。" }
                finally { busy = false }
            }
        }
    }
    result?.let { output ->
        SmallButton("打开隔离成果", !sync.busy && valid()) {
            scope.launch {
                // The validated response callback runs before the session finishes its CONNECTING transition.
                fun stillCurrent() = stillGranted() && sync.catalog?.allows(output) == true && book.edit == source
                sync.readOfficial(output, ::stillCurrent) { asset, origin ->
                    if (stillCurrent() && asset.simulated && origin == LAB_ORIGIN) {
                        navigator.openEnterpriseObject(store, asset, origin)
                    }
                }
            }
        }
    }
}
