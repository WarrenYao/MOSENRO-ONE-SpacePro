package com.mosenro.one.lab.office

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class DeskDisplayTest {
    private val actual = IntSize(1800, 1280)

    @Test fun textPreferenceCannotChangeWindowSize() {
        val pane = PaneSize().apply { this.actual = this@DeskDisplayTest.actual }
        assertEquals(DeskText.NORMAL, DeskText.read(null))
        assertEquals(DeskText.NORMAL, DeskText.read("unsupported"))
        DeskText.entries.forEach { assertEquals(it, DeskText.read(it.name)) }
        assertEquals(actual, pane.actual)
        assertNull(pane.pending)
    }

    @Test fun usePhysicalDisplayDensityAndKeepRatio() {
        assertEquals(IntSize(2070,1472), actual.scaledView(1.15, 2f, ResizeMode.PROPORTIONAL))
        assertEquals(IntSize(640,455), actual.scaledView(.001, 2f, ResizeMode.PROPORTIONAL))
        assertEquals(IntSize(5063,3600), actual.scaledView(500.0, 2f, ResizeMode.PROPORTIONAL))
        assertEquals(IntSize(320,228), actual.scaledView(.001, 1f, ResizeMode.PROPORTIONAL))
        assertNull(actual.scaledView(1.0, 2f, ResizeMode.PROPORTIONAL))
        assertNull(actual.scaledView(Double.NaN, 2f, ResizeMode.PROPORTIONAL))
        assertNull(actual.scaledView(Double.NEGATIVE_INFINITY, 2f, ResizeMode.PROPORTIONAL))
        assertNull(actual.scaledView(-1.0, 2f, ResizeMode.PROPORTIONAL))
        assertNull(actual.scaledView(1.1, 0f, ResizeMode.PROPORTIONAL))
        assertNull(IntSize.Zero.scaledView(1.1, 2f, ResizeMode.PROPORTIONAL))
        assertNull(IntSize(350, 180).scaledView(.9, 1f, ResizeMode.PROPORTIONAL))
    }

    @Test fun sideBySideDoesNotConsumeSpaceAcrossSharedEdges() {
        for (w in listOf(1000, 1800, 923)) {
            val viewport = IntSize(w, 1280)
            assertEquals(IntSize(w, 1472), viewport.scaledView(1.15, 2f, ResizeMode.HEIGHT))
            assertEquals(IntSize(w, 1113), viewport.scaledView(1 / 1.15, 2f, ResizeMode.HEIGHT))
            assertNull(viewport.scaledView(1.0, 2f, ResizeMode.HEIGHT))
        }
    }

    @Test fun heightCanChangeAtMinimumOrMaximumWidthButNeverMovesOutsideTheHeightRange() {
        assertEquals(IntSize(640, 360), IntSize(640, 432).scaledView(.01, 2f, ResizeMode.HEIGHT))
        assertEquals(IntSize(5400, 3600), IntSize(5400, 1200).scaledView(7.0, 2f, ResizeMode.HEIGHT))
        assertNull(IntSize(5400, 3600).scaledView(1.1, 2f, ResizeMode.HEIGHT))
        assertNull(IntSize(639, 720).scaledView(1.1, 2f, ResizeMode.HEIGHT))
        assertNull(actual.scaledView(Double.NaN, 2f, ResizeMode.HEIGHT))
    }

    @Test fun dispatchIsNotAReadbackAndConcurrentClicksDoNotReplaceTheOriginal() {
        val pane = PaneSize().also { it.actual = actual }
        val next = actual.scaledView(1.15, 2f, ResizeMode.PROPORTIONAL)
        pane.request(next, 1L)
        pane.request(actual.scaledView(.8, 2f, ResizeMode.PROPORTIONAL), 2L)
        assertEquals(next, pane.pending)
        assertEquals(1L, pane.started)
        assertEquals(actual, pane.original)
        pane.finish(true)
        assertNotEquals("已调整", pane.feedback)
        assertNull(pane.original)
        pane.request(next, 3L)
        pane.finish(false)
        assertEquals("系统未接受调整", pane.feedback)
    }

    @Test fun restoringUsesTheExactStartingPixelsOfThisPaneEvenAfterClamping() {
        val left = PaneSize().also { it.actual = IntSize(923,1245) }
        val middle = PaneSize().also { it.actual = actual }
        val original = left.actual
        left.request(IntSize(1100,1500), 7L)
        left.actual = IntSize(1099,1499)
        left.finish(true)
        assertEquals(original, left.original)
        assertNotEquals("已调整", left.feedback)
        left.request(left.original, 10L)
        left.actual = original
        left.finish(true)
        assertEquals("已调整", left.feedback)
        assertNull(left.original)
        assertEquals(actual, middle.actual)
        assertNull(middle.pending)
    }

    @Test fun restViewportGuardRecoversAfterRejectedExitWithoutSavingRestPillSize() {
        val guard = RestViewportGuard()
        val normal = IntSize(1800, 1280)
        val pill = IntSize(1120, 376)

        assertTrue(guard.shouldRemember(normal, restActive = false, restRequested = false))
        assertEquals(pill, guard.prepareEnter(normal, pill))
        assertFalse(guard.shouldRemember(pill, restActive = true, restRequested = true))
        guard.finishEnter(accepted = true)
        assertEquals(normal, guard.restoreTarget())

        // Simulate rejected restore on exit (ONE-14): beforeRest must clear,
        // the transient rest pill size must NOT overwrite saved size,
        // and any subsequent user manual resize must immediately persist again.
        guard.finishExit(accepted = false)
        assertNull(guard.beforeRest)
        assertFalse(guard.shouldRemember(pill, restActive = false, restRequested = false))
        val manual = IntSize(1920, 1340)
        assertTrue(guard.shouldRemember(manual, restActive = false, restRequested = false))
        // Once recovered, even returning to the old dimensions is permitted.
        assertTrue(guard.shouldRemember(pill, restActive = false, restRequested = false))
    }

    @Test fun restViewportGuardClearsStateWhenEnterIsRejectedOrExitSucceeds() {
        val guard = RestViewportGuard()
        val normal = IntSize(1800, 1280)
        val pill = IntSize(1120, 376)

        guard.prepareEnter(normal, pill)
        guard.finishEnter(accepted = false)
        assertNull(guard.beforeRest)
        assertTrue(guard.shouldRemember(normal, restActive = false, restRequested = false))

        guard.prepareEnter(normal, pill)
        guard.finishEnter(accepted = true)
        guard.finishExit(accepted = true)
        assertNull(guard.beforeRest)
        assertTrue(guard.shouldRemember(normal, restActive = false, restRequested = false))
    }
}
