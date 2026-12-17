package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.ResourceRef
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeskHistoryTest {
    private val ref = ResourceRef("module", "report-private", "18", Provenance.AUTHORIZED, issuer = "issuer-private")
    private val hash = instanceKey("work", "instance", ref)
    private val token = draftId("second")
    private val pair = "$hash,$token"
    private val empty = DeskSnapshot(DeskMode.DAY, OfficePage.FILES, WorkDesk.sides,
        false, null, null, null, emptyList())

    @Test fun incompleteBlankStartupDoesNotReplaceARealDeskButUserChangesStillCount() {
        val leftOnly = empty.copy(sides = setOf(DeskPane.LEFT))
        val waiting = setOf(DeskPane.RIGHT)
        assertTrue(leftOnly.emptyArrival(waiting))
        assertTrue(empty.copy(sides = emptySet()).emptyArrival(WorkDesk.sides))
        assertFalse(leftOnly.emptyArrival(emptySet()))
        assertFalse(leftOnly.copy(task = hash).emptyArrival(waiting))
        assertFalse(leftOnly.copy(showItems = true).emptyArrival(waiting))
        assertFalse(leftOnly.copy(mode = DeskMode.COMPANY).emptyArrival(waiting))
        assertFalse(leftOnly.copy(sides = emptySet()).emptyArrival(waiting))
    }

    @Test fun manualPinAbortsIfAnyHandleIsUnresolvedOrReadingIsNotReady() {
        val report = DeskViewKey.Report(hash)
        val chart = DeskViewKey.Chart(com.mosenro.one.lab.integration.CurveReader("work"), token)
        val position = ReadingMark("FULL", 15, 60)
        assertNull(pinDeskViews(listOf(report, null, chart), { position }, { "QUARTER/1/1" }))
        assertNull(pinDeskViews(listOf(chart, report), { null }, { "QUARTER/1/1" }))
        assertNull(pinDeskViews(listOf(report, chart), { position }, { "unreadable" }))
        val live = requireNotNull(pinDeskViews(listOf(report, chart), { position }, { "QUARTER/1/1" }))
        assertEquals(position, live.reports[hash])
        assertEquals("QUARTER/1/1", live.charts[token]?.encode())
    }

    @Test fun localWindowsSaveOfflineAndChartDefaultsAreDifferentFromInvalidMarks() {
        assertEquals(SavedViews(), pinDeskViews(listOf(DeskViewKey.Plain),
            { error("unexpected reader") }, { error("unexpected chart") }))
        val chart = DeskViewKey.Chart(com.mosenro.one.lab.integration.CurveReader("work", "asset"), token)
        assertNull(pinDeskViews(listOf(chart), { null }, { "QUARTER/1/1" }))
        assertEquals("FULL/0/-", pinDeskViews(listOf(chart), { null }, { null })?.charts?.get(token)?.encode())
    }

    @Test fun manualViewsPinTheOldPageAndCurveWithoutChangingOpenWindowIdentity() {
        val position = ReadingMark("FULL", 15, 60)
        val chart = com.mosenro.one.lab.integration.CurveBookmark(
            com.mosenro.one.lab.integration.CurveWindow.QUARTER, true, 1)
        val latest = empty.copy(windows = listOf(DeskHandle(DeskContent.READER, hash),
            DeskHandle(DeskContent.COMPARISON, hash, pair)))
        val manual = latest.copy(views = SavedViews(mapOf(hash to position), mapOf(token to chart)))
        assertNotEquals(latest, manual)
        assertEquals(latest.windows, manual.windows)
        assertFalse(JSONObject(latest.encode()).has("views"))
        assertEquals(SavedViews(), DeskSnapshot.decode(latest.encode()).views)
        assertEquals(manual, DeskSnapshot.decode(manual.encode()))
        assertFalse(manual.encode().contains(ref.id))
        assertThrows(IllegalArgumentException::class.java) { SavedViews(mapOf("cleartext" to position)) }
        assertThrows(IllegalArgumentException::class.java) {
            DeskSnapshot.decode(manual.encode().replace("QUARTER", "SECRET"))
        }
    }

    @Test fun cleanLaunchAndIntentionalSelectionsAreDistinct() {
        assertTrue(empty.clean)
        assertEquals(empty, DeskSnapshot.decode(empty.encode()))
        assertFalse(empty.copy(mode = DeskMode.COMPANY).clean)
        assertFalse(empty.copy(sides = setOf(DeskPane.RIGHT)).clean)
        assertFalse(empty.copy(task = hash).clean)
        assertFalse(empty.copy(showItems = true).clean)
    }

    @Test fun versionedReferencesCannotCollideAcrossInstances() {
        val keys = setOf(hash, instanceKey("other", "instance", ref), instanceKey("work", "other", ref),
            instanceKey("work", "instance", ref.copy(issuer = "other")),
            instanceKey("work", "instance", ref.copy(version = "19")),
            instanceKey("work", "instance", ref.copy(provenance = Provenance.SIMULATED)))
        assertEquals(6, keys.size)
    }

    @Test fun everyKindRoundTripsWithoutCredentialsOrBody() {
        val windows = DeskContent.entries.map { kind ->
            when (kind) {
                DeskContent.COMPARISON -> DeskHandle(kind, hash, pair)
                DeskContent.OFFICE, DeskContent.LIBRARY, DeskContent.WIDGETS -> DeskHandle(kind)
                else -> DeskHandle(kind, hash, left = kind == DeskContent.CHART)
            }
        }
        val before = empty.copy(mode = DeskMode.BACKTEST, task = hash, owner = token, experiment = pair, windows = windows)
        val encoded = before.encode()
        assertFalse(encoded.contains("private"))
        assertEquals(before, DeskSnapshot.decode(encoded))
    }

    @Test fun corruptAndAmbiguousHandlesFailClosed() {
        for (field in listOf("experiment", "task", "owner", "schema", "mode")) {
            val broken = JSONObject(empty.encode()).put(field, "raw").toString()
            assertTrue(runCatching { DeskSnapshot.decode(broken) }.isFailure)
        }
        assertTrue(runCatching { DeskHandle(DeskContent.READER) }.isFailure)
        assertTrue(runCatching { DeskHandle(DeskContent.COMPARISON, hash, hash) }.isFailure)
        assertTrue(runCatching { empty.copy(windows = List(2) { DeskHandle(DeskContent.OFFICE) }) }.isFailure)
    }

    @Test fun selectivelyShownItemsRoundTripAndBlankScreenKeepsNoItems() {
        val choice = empty.copy(exposed = setOf(hash, token))
        assertFalse(choice.clean)
        assertEquals(choice, DeskSnapshot.decode(choice.encode()))
        assertEquals(empty, DeskSnapshot.decode(JSONObject(empty.encode()).apply { remove("exposed") }.toString()))
        assertTrue(runCatching { empty.copy(exposed = setOf("url")) }.isFailure)
    }

    @Test fun widgetPlacementLeavesTheSideWindowsAndOldPosesAlone() {
        val layout = com.mosenro.one.lab.objects.ObjectLayout.initial()
        val landing = requireNotNull(com.mosenro.one.lab.objects.ObjectRules.widgetLanding(layout))
        assertTrue(landing.y < 1.15f)
        assertTrue(layout.poses.values.none { it.distanceSquared(landing) < .28f * .28f })
    }

    @Test fun readerOpensAfterItsDirectoryRegardlessOfMapOrder() {
        val page = DeskHandle(DeskContent.DETAIL, hash)
        val shelf = DeskHandle(DeskContent.OFFICE)
        assertEquals(listOf(shelf, page), listOf(page, shelf).inPresentationOrder())
        assertEquals(listOf(shelf, page), listOf(shelf, page).inPresentationOrder())
    }

    @Test fun compactChangesViewportWidthNotStoredReferences() {
        for (pane in DeskPane.entries) {
            assertTrue(deskViewport(pane, true).first < deskViewport(pane, false).first)
            assertEquals(640, deskViewport(pane, true).second)
        }
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        assertEquals("2026-12-14 08:15 本地", localDeskStamp("2026-12-14T00:15:00Z", zone))
        assertEquals("2026-12-14", localDeskStamp("2026-12-14", zone))
    }

    @Test fun restoringAnotherInstanceOfOneSourceCannotBeSatisfiedByAnExistingWindow() {
        val first = DeskHandle(DeskContent.DETAIL, hash)
        val second = DeskHandle(DeskContent.DETAIL, instanceKey("work", "other", ref))
        val portrait = DeskHandle(DeskContent.READER, second.key)
        val partial = empty.copy(windows = listOf(first, portrait))
        assertFalse(partial.hasMounted(setOf(second), null))
        assertFalse(partial.hasMounted(setOf(first, second), empty.sides))
        val full = partial.copy(windows = partial.windows + second)
        assertTrue(full.hasMounted(setOf(second), null))
        assertTrue(full.hasMounted(setOf(first, second, portrait), empty.sides))
        assertFalse(full.copy(windows = listOf(first, second)).hasMounted(setOf(portrait), null))
    }

    @Test fun wholeDeskChecksMissingAndExtraPanesEvenWithoutDocuments() {
        val rightOnly = setOf(DeskPane.RIGHT)
        val missing = empty.copy(sides = rightOnly)
        assertFalse(missing.hasMounted(emptySet(), empty.sides))
        assertFalse(empty.hasMounted(emptySet(), rightOnly))
        assertTrue(missing.hasMounted(emptySet(), rightOnly))
        val chart = DeskHandle(DeskContent.CHART, hash, left = true)
        val mounted = missing.copy(windows = listOf(chart))
        assertTrue(mounted.hasMounted(setOf(chart), null))
        assertFalse(mounted.hasMounted(setOf(chart.copy(left = false)), null))
    }

    @Test fun placementIsScopedToOneOpenEvenOnReentryAndFailure() {
        val placement = ChartPlacement()
        assertNull(placement.current)
        placement.open("ws:first", true) {
            val first = ChartPlacement.Anchor("ws:first", true)
            assertEquals(first, placement.current)
            val failure = runCatching {
                placement.open("ws:second", false) {
                    assertEquals(ChartPlacement.Anchor("ws:second", false), placement.current)
                    error("simulated navigator failure")
                }
            }
            assertTrue(failure.exceptionOrNull() is IllegalStateException)
            assertEquals(first, placement.current)
            val other = java.util.concurrent.FutureTask { placement.current }
            Thread(other).apply { start(); join() }
            assertNull(other.get())
        }
        assertNull(placement.current)
        placement.open("ws:first", false) {
            assertEquals(ChartPlacement.Anchor("ws:first", false), placement.current)
        }
        assertNull(placement.current)
    }

    @Test fun comparisonChecksOrderedUniqueRunsAndSeparateFileGrants() {
        val a = BridgeResource.RC125
        val b = BridgeResource.RC124
        val curve = BridgeRunCurve(a, 52_079)
        val grant = BridgeCatalog("rev", emptyList(), setOf("rc"),
            setOf(a.path, b.path, curve.path, BridgeRunCurve(b, 52_079).path))
        fun id(r: BridgeResource) = draftId(r.module, r.assetId, r.version, r.digest)
        val window = DeskHandle(DeskContent.COMPARISON, draftId("origin"), "${id(b)},${id(a)}")
        assertEquals(listOf(b, a), window.comparisonRuns("origin", grant))
        assertNull(window.comparisonRuns("elsewhere", grant))
        assertNull(window.copy(pairKey = "${id(b)},${id(b)}").comparisonRuns("origin", grant))
        assertNull(window.comparisonRuns("origin", grant.copy(paths = grant.paths - b.path)))
        assertNull(window.comparisonRuns("origin", grant.copy(isolated = true)))
        val record = AssetRecord(a.assetId, AssetType.BACKTEST, a.module, a.title, a.version,
            "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null, emptyMap(), null, null,
            emptyList(), emptyList(), curveSource = curve)
        val revoked = grant.copy(paths = grant.paths - curve.path)
        assertTrue(revoked.allows(a))
        assertEquals(curve, a.restorableCurve(grant, record))
        assertNull(a.restorableCurve(revoked, record))
        assertNull(a.restorableCurve(grant, null))
        assertNull(a.restorableCurve(grant, record.copy(curveSource = null)))
        assertNull(a.restorableCurve(grant, record.copy(curveSource = curve.copy(rows = 1))))
        assertNull(a.restorableCurve(grant, record.copy(simulated = true)))
        assertNull(b.restorableCurve(grant, record))
    }

    @Test fun readingProgressStoresOnlyPageBlockAndOffset() {
        val mark = ReadingMark("FULL", 162, 72)
        assertEquals(mark, ReadingMark.decode(mark.encode()))
        for (invalid in listOf("SCROLL/0/1", "SOURCE/-1/0", "FULL/0/-1", "EVIDENCE/2/3/4")) {
            assertTrue(runCatching { ReadingMark.decode(invalid) }.isFailure)
        }
    }
}
