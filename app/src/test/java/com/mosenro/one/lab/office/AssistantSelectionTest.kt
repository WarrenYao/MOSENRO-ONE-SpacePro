package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.ResourceRef
import org.junit.Assert.*
import org.junit.Test

class AssistantSelectionTest {
    private val report = BridgeResource.BAW
    private val other = BridgeResource.KOTLER
    private val first = BridgeResource.RC125
    private val second = BridgeResource.RC124
    private val items = listOf(report, other, first, second)
    private val catalog = BridgeCatalog("test", emptyList(), items.map { it.scope }.toSet(),
        items.map { it.path }.toSet(), candidates = items)
    private val day = AssistantSelection("work", "issuer", 1, DeskMode.DAY, catalog, null, emptyMap())
    private val runs = DeskRuns(day.workspace, day.issuer, catalog)
    private val desk = day.copy(mode = DeskMode.BACKTEST, checkpoint = runs.keyFor(second, first))
    private fun readers(vararg sources: BridgeResource?) = day.copy(reports =
        sources.mapIndexed { index, source -> ("window" to index.toString()) to source }.toMap())
    private fun ask(phrase: String, previous: OfficeIntent = OfficeIntent.UNKNOWN) = AssistantRouter.local(phrase, previous)

    @Test fun openReportOverridesEarlierTopicAndDoesNotGuessFromAnEmptyDesk() {
        val request = ask("这份报告讲了什么？", OfficeIntent.KOTLER)
        val bound = readers(report).bind(request)
        assertEquals(OfficeIntent.ANTIGRAVITY, bound.intent)
        assertEquals(listOf(report), bound.target?.sources)
        assertTrue(bound.matches(readers(report)))
        assertNull(day.bind(request).target)
        assertNotNull(day.bind(request).hint)
        assertEquals(OfficeIntent.KOTLER, readers(other).bind(ask("当前的研究报告")).intent)
        assertEquals(OfficeIntent.KOTLER, readers(report).bind(ask("科特勒最新情报")).intent)
        assertNull(ask("不要打开这份报告").reference)
        assertNull(ask("记录想法：这份报告讲了什么").reference)
    }

    @Test fun reportSynonymCannotReuseEarlierTopicOrOpenAnotherInstance() {
        val solo = day.copy(reports = mapOf(("portrait" to "work:second") to report))
        for (phrase in listOf("这份研报讲了什么", "正在读的研报", "这篇行业研报")) {
            val ask = ask(phrase, OfficeIntent.KOTLER)
            val selection = solo.bind(ask)
            assertEquals(OfficeIntent.ANTIGRAVITY, selection.intent)
            val action = reportAnswer("摘要", report, selection.target).effect
            assertEquals(AssistantEffect.Report(report, "portrait" to "work:second"), action)
            val multi = readers(report, report).bind(ask)
            assertNull(reportAnswer("摘要", report, multi.target).effect)
            assertFalse(selection.matches(readers(report)))
        }
        assertNotNull(solo.bind(ask("继续研究这份研报", OfficeIntent.KOTLER)).hint)
    }

    @Test fun theSameSourceTwiceIsUnambiguousButChangingWindowsCancelsConfirmation() {
        val request = ask("打开这份报告")
        val same = readers(report, report)
        val turn = same.bind(request)
        assertEquals(listOf(report), turn.target?.sources)
        assertTrue(turn.matches(same))
        assertFalse(turn.matches(readers(report)))
        assertFalse(turn.matches(readers(other)))
        assertFalse(turn.matches(day))
        assertFalse(turn.matches(null))
        for (ambiguous in listOf(readers(report, other), readers(null), readers(report, null),
            readers(report, report.copy(version = "next")))) {
            assertNotNull(ambiguous.bind(request).hint)
            assertNull(ambiguous.bind(request).target)
            assertFalse(turn.matches(ambiguous))
        }
    }

    @Test fun reportTargetDoesNotCrossWorkspaceOrGrantBoundaries() {
        val scene = readers(report)
        val turn = scene.bind(ask("这篇报告"))
        assertFalse(turn.matches(scene.copy(workspace = "other")))
        assertFalse(turn.matches(scene.copy(epoch = 2)))
        assertFalse(turn.matches(scene.copy(issuer = "other")))
        assertFalse(turn.matches(scene.copy(catalog = catalog.copy(scopes = setOf("kotler")))))
        val ref = ResourceRef(report.module, report.assetId, report.version, Provenance.AUTHORIZED, issuer = day.issuer)
        assertEquals(report, catalog.reportFor(day.issuer, ref))
        assertNull(catalog.reportFor("other", ref))
        assertNull(catalog.reportFor(day.issuer, ref.copy(version = "next")))
        assertNull(catalog.reportFor(day.issuer, ref.copy(provenance = Provenance.SIMULATED)))
        assertNull(catalog.copy(paths = emptySet()).reportFor(day.issuer, ref))
        assertNull(catalog.copy(isolated = true).reportFor(day.issuer, ref))
    }

    @Test fun draftShortcutNeverSilentlyUsesAnEarlierTopicWhenADifferentReaderIsOpen() {
        val request = ask("继续研究这份情报", OfficeIntent.KOTLER)
        val shortcut = day.bind(request)
        assertEquals(OfficeIntent.DRAFT, shortcut.intent)
        assertEquals(listOf(other), shortcut.target?.sources)
        assertFalse(shortcut.matches(readers(report)))
        assertNotNull(readers(report).bind(request).hint)
        assertNull(readers(report, other).bind(request).target)
        assertEquals(listOf(other), readers(other).bind(request).target?.sources)
    }

    @Test fun comparisonKeepsPrimaryFirstAndInvalidatesOnSwapExitAndRevocation() {
        val request = ask("这两份正式回测有什么区别？")
        for (mode in listOf(DeskMode.BACKTEST, DeskMode.STRATEGY)) {
            val active = desk.copy(mode = mode)
            val turn = active.bind(request)
            assertEquals(listOf(second, first), turn.target?.sources)
            assertTrue(turn.matches(active))
            assertFalse(turn.matches(active.copy(checkpoint = runs.keyFor(first, second))))
            assertFalse(turn.matches(active.copy(checkpoint = runs.keyFor(second))))
            assertFalse(turn.matches(active.copy(checkpoint = null)))
            assertFalse(turn.matches(active.copy(mode = DeskMode.DAY)))
            assertFalse(turn.matches(active.copy(catalog = catalog.copy(paths = setOf(first.path)))))
            assertFalse(turn.matches(active.copy(workspace = "other")))
        }
    }

    @Test fun pointingNeverFallsBackToTwoDirectoryRowsAndSingleOrStaleSelectionsRequireClarification() {
        val general = ask("两份正式回测有什么区别？")
        assertEquals(listOf(first, second), day.bind(general).target?.sources)
        assertEquals(listOf(second, first), desk.bind(general).target?.sources)
        for (text in listOf("这两份回测有什么差别", "这两份有什么差别", "比较当前的实验")) {
            val request = ask(text)
            assertNotNull(day.bind(request).hint)
            assertNull(day.bind(request).target)
            assertNull(desk.copy(checkpoint = null).bind(request).target)
            assertNull(desk.copy(mode = DeskMode.COMPANY).bind(request).target)
            assertEquals(listOf(second, first), desk.bind(request).target?.sources)
        }
        assertNull(desk.copy(checkpoint = "0".repeat(64)).bind(general).target)
        assertNull(desk.copy(checkpoint = runs.keyFor(first)).bind(general).target)
        val proposed = desk.bind(AssistantRouter.fromModel("这两次实验的表现相差在哪儿", "COMPARE"))
        assertTrue(proposed.needsReadConfirmation)
        assertTrue(proposed.copy(reviewed = true).matches(desk))
        assertFalse(proposed.copy(reviewed = true).matches(day))
    }
}
