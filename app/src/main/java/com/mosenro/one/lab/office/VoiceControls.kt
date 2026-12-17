package com.mosenro.one.lab.office

import android.Manifest
import android.os.Bundle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.integration.openEnterpriseObject
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun VoiceControls(store: WorkspaceStore, onClose: () -> Unit, onAction: (OfficeAction) -> Unit) {
    // On access changes, also release the mic and discard any half-confirmed model proposal.
    key(store.workspaceId, store.objects, store.enterprise.access, store.enterprise.catalog, store.enterprise.authEpoch,
        store.agendaOwner()) {
        // Only typed, unsent text survives a desk switch. Speech and grants are mode-bound.
        val draft = remember { mutableStateOf("") }
        key(store.desk.mode) { CommandPanel(store, draft, onClose, onAction) }
    }
}

@Composable
private fun CommandPanel(
    store: WorkspaceStore, draft: MutableState<String>, onClose: () -> Unit, onAction: (OfficeAction) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val speech = remember(context) { LocalSpeech(context) }
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val owner = LocalActivityResultRegistryOwner.current
    val permission = if (owner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            speech.stop(if (granted) "已授权，点「开始说话」即可收音。" else "麦克风未授权，可输入文字指令。")
        }
    } else null
    val session = store.enterprise
    val reader = session.access
    val catalog = session.catalog
    val workspace = store.workspaceId
    val mode = store.desk.mode
    val agendaOwner = store.agendaOwner()
    val epoch = session.authEpoch
    val objects = store.objects
    val memory = store.office.dialogue
    val identity = catalog ?: reader ?: store.objects
    var previous by remember { mutableStateOf(memory.previous(workspace, identity)) }
    var input by remember { mutableStateOf(draft.value) }
    fun updateDraft(value: String) {
        input = value
        draft.value = value
    }
    var asked by remember { mutableStateOf<AssistantTurn?>(null) }
    var confirmModel by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val busy = job != null

    fun active() = workspace == store.workspaceId && store.objects === objects &&
        store.desk.mode == mode && store.agendaOwner() == agendaOwner &&
        session.access === reader && session.catalog === catalog && session.authEpoch == epoch
    fun rememberTopic(topic: OfficeIntent) {
        memory.remember(workspace, identity, topic)
        previous = memory.previous(workspace, identity)
    }
    fun cancel(message: String = "") {
        job?.cancel()
        job = null
        confirmModel = false
        speech.stop(message)
    }
    fun clear() {
        cancel("已清空本次对话。")
        rememberTopic(OfficeIntent.CANCEL)
        asked = null
        updateDraft("")
    }

    DisposableEffect(owner, speech) {
        val lifecycle = (owner as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) cancel()
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            cancel()
        }
    }

    fun answer(useModel: Boolean, reviewed: AssistantTurn? = null) {
        if (job != null || input.isBlank() || speech.listening || !active()) return
        if (useModel && !(officeAiAvailable && confirmModel && AssistantRouter.canSendTest(input))) return
        val phrase = input
        val topic = previous
        val local = AssistantRouter.local(phrase, topic)
        // Snapshot only local identifiers before the first suspension. A reviewed proposal
        // keeps this original selection through loading, rendering and final confirmation.
        val selection = if (reviewed == null && !local.personal) store.assistantSelection() else null
        confirmModel = false
        asked = null
        speech.stop(if (useModel) "隔离模型正在识别话题…" else "正在核对本机可用资料…")
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val request = when {
                    reviewed?.needsReadConfirmation == true -> reviewed.copy(reviewed = true)
                    useModel -> AssistantRouter.fromModel(phrase, isolatedIntent(phrase, topic.name))
                    else -> local
                }
                ensureActive()
                if (!active()) return@launch
                val next = selection?.bind(request, session.officialTask) ?: request
                if (next.intent == OfficeIntent.CANCEL) {
                    clear()
                    return@launch
                }
                // Model suggestions remain inert until a person reviews them. Never let
                // a remote response initiate even a read without an explicit local action.
                if (!useModel) loadAssistantFacts(store, next)
                ensureActive()
                if (!active()) return@launch
                asked = next
                if (!useModel) rememberTopic(next.intent)
                speech.stop()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                asked = AssistantTurn(OfficeIntent.UNKNOWN, hint = if (useModel)
                    "隔离模型未返回可用结果。仍可使用本机回答。" else "读取未完成，请核对连接后重试。")
                speech.stop()
            } finally {
                if (job === coroutineContext[Job]) job = null
            }
        }
        job = task
        task.start()
    }

    val local = remember(input, previous) { AssistantRouter.local(input, previous) }
    val turn = asked ?: local.takeIf { it.canPreview }
    val result = if (!confirmModel && !busy && !speech.listening && turn != null) {
        // Re-evaluate at day and minute boundaries without reissuing the Office request.
        assistantAnswer(store, turn, localMinute().atZone(java.time.ZoneId.systemDefault()))
    } else null

    fun execute(confirmed: AssistantTurn, shown: AssistantEffect) {
        if (!active() || job != null || speech.listening || confirmed.needsReadConfirmation ||
            ((confirmed.target != null || confirmed.agendaFilter != null || confirmed.taskPeriod != null) && asked !== confirmed) ||
            (confirmed.personal && AssistantRouter.local(input, previous) != confirmed) ||
            assistantAnswer(store, confirmed).effect != shown) {
            speech.stop("会话或来源已变更，请重新核对。")
            return
        }
        speech.stop()
        rememberTopic(confirmed.intent)
        when (shown) {
            is AssistantEffect.SaveLocal -> {
                val book = store.office.secretary
                val current = book.agenda(shown.owner) ?: return
                val task = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        if (!active() || store.agendaOwner() != shown.owner) return@launch
                        val saved = book.save(shown.owner, current, current.add(shown.text, shown.date, shown.at))
                        if (active() && saved) {
                            updateDraft("")
                            asked = null
                            speech.stop("已保存到本机「想法与安排」。")
                        } else if (active()) speech.stop("没有保存，请核对本机记录后重试。")
                    } finally {
                        if (job === coroutineContext[Job]) job = null
                    }
                }
                job = task
                task.start()
            }
            is AssistantEffect.OpenAgenda -> {
                if (shown.owner != store.agendaOwner() || store.office.secretary.agenda(shown.owner) == null) return
                store.office.openAgenda(shown.filter)
            }
            is AssistantEffect.SwitchDesk -> {
                if (store.desk.restoring || store.enterprise.busy || store.arranging || store.officeBreak.requested || store.officeBreak.active) {
                    speech.stop("请先返回办公，等待布局恢复完成。")
                    return
                }
                store.desk.choose(shown.mode)
                store.desk.openSides(navigator, store)
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            is AssistantEffect.Navigate -> onAction(shown.action)
            is AssistantEffect.Draft -> {
                startResearchDraft(store, shown.source)
                onAction(OfficeAction.Open(OfficePage.TASKS))
            }
            is AssistantEffect.Report -> {
                val issuer = reader?.issuer ?: return
                val asset = store.readonly.official(issuer, shown.source)
                if (asset == null || asset.simulated != shown.source.isolated || !session.directoryCurrent) {
                    speech.stop("请先在本机读取并核对报告。")
                    return
                }
                val bound = shown.reader
                if (bound != null) {
                    // Reuse the original reader and orientation. A different visible reference
                    // to the same asset may have a completely different reading position.
                    val window = store.officeBreak.windows().singleOrNull {
                        it.id == bound.first && it.tag == bound.second
                    } ?: return
                    navigator.openWindowContainer(window.id, window.tag, window.args)
                    navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
                } else if (navigator.openEnterpriseObject(store, asset, issuer) == null) {
                    speech.stop("无法展开该对象，请在报告页核对。")
                } else navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            is AssistantEffect.Chart -> {
                val issuer = reader?.issuer ?: return
                for (source in shown.pair) {
                    val curve = store.readonly.official(issuer, source)?.curveSource ?: return
                    if (curve.allowedBy(session.catalog)) session.readOfficialCurve(curve)
                }
                navigator.openWindowContainer(RESEARCH_FOCUS, workspace, Bundle().apply {
                    putString("workspace", workspace)
                    putString("origin", draftId(issuer))
                    putStringArray("pair", shown.pair.map { draftId(it.module, it.assetId, it.version, it.digest) }.toTypedArray())
                })
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            AssistantEffect.HideOffice -> {
                navigator.closeWindowContainer(OFFICE_ID, "office")
                clear()
                speech.stop("已请求收起企业办公窗，可从菜单恢复。")
            }
            AssistantEffect.Organize -> {
                if (store.arranging || store.objects.grabbed != null) {
                    speech.stop("请先松开物件，等待摆放完成。")
                } else {
                    store.objects.arrangeOffice(store.office.pose.takeUnless { store.office.hidden })
                    updateDraft("")
                    asked = null
                    speech.stop(store.objects.status)
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceStrip {
            SmallButton(if (speech.listening) "取消收音" else "开始说话", !busy) {
                if (speech.listening) speech.stop("已取消收音。")
                else {
                    asked = null
                    confirmModel = false
                    speech.listen(permission?.let { { it.launch(Manifest.permission.RECORD_AUDIO) } }) {
                        if (active()) input = it
                    }
                }
            }
            if (speech.listening) SmallButton("说完了", speech.canFinish) { speech.finish() }
            else SmallButton(if (speech.speaking) "停止朗读" else "朗读提示", !busy) {
                if (speech.speaking) speech.stop() else speech.readPrompt(turn?.navigation, turn?.intent ?: previous)
            }
            SmallButton("收起指令") {
                cancel()
                onClose()
            }
        }
        val instructions = when {
            result?.selectionChanged == true -> "原确认已取消。点「本机回答」可按当前选择重新查询。"
            previous != OfficeIntent.UNKNOWN -> "上文 · ${previous.label}   可继续追问，执行前需确认。"
            else -> "本机指令 · 可问「我在看什么」或说「切换到策略模式」。"
        }
        Text(speech.notice.ifEmpty { instructions }, style = PicoTheme.typography.bodySmall)
        TextField(
            value = input,
            onValueChange = {
                speech.stop()
                updateDraft(it)
                asked = null
                confirmModel = false
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "本机文字指令" },
            singleLine = true,
            enabled = !speech.listening && !busy,
            colors = TextFieldDefaults.textFieldColors(
                backgroundColor = Color(0xFFE3EEEE), focusedColor = Color(0xFFF6FAF9),
                textColor = Color(0xFF12292F), placeholderColor = Color(0xFF3B5359),
            ),
            placeholder = { Text("试试「安排明天 09:30 查看报告」或「今天有哪些个人安排」", color = Color(0xFF3B5359)) },
        )
        if (busy) SmallButton("取消查询") { cancel("已取消查询。") }
        else if (confirmModel) {
            Text("仅将上方测试例句和上轮话题「${previous.label}」交给 Codex 分类。不发送业务资料、录音或对话记录。", style = PicoTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("确认发送本句") { answer(true) }
                SmallButton("取消发送") { confirmModel = false }
            }
        } else if (!speech.listening) {
            ChoiceStrip {
                SmallButton("本机回答", input.isNotBlank() && (!session.busy || local.personal)) { answer(false) }
                if (officeAiAvailable) {
                    SmallButton("隔离模型", AssistantRouter.canSendTest(input)) {
                        speech.stop()
                        confirmModel = true
                    }
                    SmallButton(if (input.isBlank()) "测试例句" else "换一句例句",
                        input.isBlank() || AssistantRouter.canSendTest(input)) {
                        speech.stop()
                        val samples = AssistantRouter.testPhrases
                        input = samples[(samples.indexOf(input) + 1) % samples.size]
                        asked = null
                    }
                }
                if (previous != OfficeIntent.UNKNOWN || input.isNotEmpty()) SmallButton("清空对话") { clear() }
            }
            if (officeAiAvailable && turn == null) {
                Text("隔离模型仅接收预设例句。自由输入和语音可用本机规则处理。", style = PicoTheme.typography.bodySmall)
            }
            if (turn != null && result != null) {
                val origin = (if (turn.model) "隔离模型 · ${turn.intent.label}" else "本机规则") +
                    (if (catalog?.isolated == true) " · 隔离数据" else "")
                val effect = result.effect
                val needsRead = turn.needsReadConfirmation
                if (needsRead) {
                    SmallButton("确认在本机查询", !session.busy) { answer(false, turn) }
                } else if (effect != null) {
                    val offline = effect is AssistantEffect.Navigate || effect is AssistantEffect.SaveLocal ||
                        effect is AssistantEffect.OpenAgenda
                    SmallButton(result.label, !session.busy || offline) { execute(turn, effect) }
                }
                val content = if (needsRead) "确认后只查询本机获准数据，不会发送业务内容。" else result.text
                Text("${origin}\n${content}", color = Color(0xFFF3FAF7),
                    style = PicoTheme.typography.bodyMediumMultiline,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF203B39),
                        RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)).padding(10.dp))
            } else if (local.reference == AssistantReference.SELECTED_EMPLOYEE_TASK) {
                Text("点「本机回答」核对选中员工的任务。", style = PicoTheme.typography.bodySmall)
            } else if (local.taskPeriod != null) {
                Text("点「本机回答」核对当前 Office 任务和本机安排。", style = PicoTheme.typography.bodySmall)
            } else if (local.strategyQuestion != null) {
                Text("点「本机回答」核对中窗策略，仅使用已加载的历史配置。", style = PicoTheme.typography.bodySmall)
            } else if (local.agendaFilter != null) {
                Text("点「本机回答」查看个人安排摘要。", style = PicoTheme.typography.bodySmall)
            } else if (input.isNotBlank() && local.intent == OfficeIntent.UNKNOWN && local.reference == null &&
                !(officeAiAvailable && AssistantRouter.canSendTest(input))) {
                Text(local.hint ?: "未匹配指令。可改用「打开今日任务」或「查看报告」。", style = PicoTheme.typography.bodySmall)
            }
        }
    }
}
