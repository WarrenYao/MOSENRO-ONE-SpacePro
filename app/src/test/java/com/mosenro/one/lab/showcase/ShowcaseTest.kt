package com.mosenro.one.lab.showcase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowcaseTest {
    @Test
    fun datasetEnforcesOfficialMetricsAndSanitization() {
        val data = ShowcaseRepository.dataset
        assertEquals(14, data.quotes.size)
        assertTrue(data.quotes.any { it.symbol == "US10Y" })
        assertTrue(data.quotes.any { it.symbol == "US02Y" })
        assertEquals(6, data.employees.size)
        assertEquals(3, data.factors.size)
        assertEquals(2, data.strategies.size)
        assertEquals(2, data.reports.size)
        assertEquals(6, data.reports[1].ledger.size)

        // Crypto runs have 5 official metrics; A-share enforces 4 metrics with zero Sharpe estimate
        val crypto = data.runs.first { it.market == "crypto" }
        assertTrue(crypto.metrics.keys.containsAll(listOf("累积净值", "年化收益", "最大回撤", "夏普比率", "收益回撤比")))
        val ashare = data.runs.first { it.market == "ashare" }
        assertTrue(ashare.metrics.keys.containsAll(listOf("累计收益", "年化收益", "最大回撤", "总手续费")))
        assertNull(ashare.sharpe)
        assertFalse(ashare.metrics.containsKey("夏普比率"))

        // Factor 3-tab cards include 5-quantile paths & A-share Rank IC
        val ashareFactor = data.factors.first { it.analysis.market == "ashare" }
        assertEquals(5, ashareFactor.analysis.groups.size)
        assertEquals(12, ashareFactor.analysis.icSeries.size)
        assertTrue(ashareFactor.analysis.usedInStrategies.isNotEmpty())
    }

    @Test
    fun voskHomophoneNormalizationFixesRealHeadsetTranscripts() {
        assertEquals(
            "贾维斯帮我打开一下科特勒这员工",
            ShowcaseState.normalizeSpeech("脚意思当我打开一下磕头了这员工"),
        )
        assertEquals(
            "帮我打开策略回测",
            ShowcaseState.normalizeSpeech("帮我打开策略回撤"),
        )
        assertEquals(
            "打开Antigravity报告",
            ShowcaseState.normalizeSpeech("打开反重力报告"),
        )
        assertEquals(
            "看看沪深 300和中证 1000",
            ShowcaseState.normalizeSpeech("看看沪深三百和中证一千"),
        )
    }

    @Test
    fun resolveLabelCoversAllAssetKinds() {
        assertEquals("quote", resolveShowcaseLabel("q-btc").first)
        assertEquals("employee", resolveShowcaseLabel("emp-kotler").first)
        assertEquals("factor", resolveShowcaseLabel("f-dsv20").first)
        assertEquals("run", resolveShowcaseLabel("run-crypto-01").first)
        assertEquals("report", resolveShowcaseLabel("rep-antigravity").first)
        assertEquals("strategy", resolveShowcaseLabel("str-01").first)
        assertEquals("task", resolveShowcaseLabel("task-01").first)
    }

    @Test
    fun pullOutCardGestureThresholdsAndDirectionWorkCorrectly() {
        assertEquals(0f, pullOutProgress(0f, 100f), 0.001f)
        assertEquals(0.5f, pullOutProgress(50f, 100f), 0.001f)
        assertEquals(1f, pullOutProgress(-150f, 100f), 0.001f)
        assertEquals("right", pullOutDirection(80f))
        assertEquals("left", pullOutDirection(-80f))
        assertFalse(shouldExtractOnRelease(59f, 62f))
        assertTrue(shouldExtractOnRelease(62f, 62f))
        assertTrue(shouldExtractOnRelease(-70f, 62f))
        assertFalse(shouldExtractOnDrag(90f, 118f))
        assertTrue(shouldExtractOnDrag(-120f, 118f))
        assertEquals(148f, dampedPullOffset(500f, 92f, 148f), 0.001f)
        assertEquals(-148f, dampedPullOffset(-500f, 92f, 148f), 0.001f)
    }

    @Test
    fun fullSpace3dMathHandlesTrashMergeOrbAndScale() {
        val trashPose = ShowcaseSpaceMath.TRASH_POSE
        assertTrue(ShowcaseSpaceMath.isOverTrash(trashPose))
        assertTrue(ShowcaseSpaceMath.isOverTrash(SpatialPose3D(0.1f, 0.98f, -1.2f)))
        assertFalse(ShowcaseSpaceMath.isOverTrash(SpatialPose3D(0f, 1.50f, -1.2f)))

        assertTrue(ShowcaseSpaceMath.isOverOrb(ShowcaseSpaceMath.DEFAULT_ORB_POSE, ShowcaseSpaceMath.DEFAULT_ORB_POSE))
        assertFalse(ShowcaseSpaceMath.isOverOrb(SpatialPose3D(0.6f, 1.5f, -1.2f), ShowcaseSpaceMath.DEFAULT_ORB_POSE))

        assertEquals(0.60f, ShowcaseSpaceMath.clampScale(0.1f), 0.001f)
        assertEquals(2.10f, ShowcaseSpaceMath.clampScale(4.0f), 0.001f)
        assertEquals(1.0f, ShowcaseSpaceMath.clampScale(Float.NaN), 0.001f)

        val btc = FloatingPanelItem("u1", "quote", "q-btc", null, SpatialPose3D(0f, 1.48f, -1.2f))
        val ethNear = FloatingPanelItem("u2", "quote", "q-eth", null, SpatialPose3D(0.18f, 1.46f, -1.2f))
        val solFar = FloatingPanelItem("u3", "quote", "q-sol", null, SpatialPose3D(1.10f, 1.48f, -1.2f))
        val runNear = FloatingPanelItem("u4", "run", "run-crypto-01", null, SpatialPose3D(0.05f, 1.48f, -1.2f))

        assertEquals("u2", ShowcaseSpaceMath.findMergeTarget(btc, listOf(btc, ethNear, solFar, runNear))?.uid)
        assertNull(ShowcaseSpaceMath.findMergeTarget(btc, listOf(btc, solFar, runNear)))

        // Dragging high above eye level tilts panel downward (positive pitch); dragging low tilts upward (negative pitch).
        assertTrue(ShowcaseSpaceMath.faceUserPitchDeg(0f, 2.05f, -1.2f) > 15f)
        assertTrue(ShowcaseSpaceMath.faceUserPitchDeg(0f, 1.05f, -1.2f) < -15f)
        assertEquals(0f, ShowcaseSpaceMath.faceUserPitchDeg(0f, ShowcaseSpaceMath.EYE_Y_M, -1.2f), 0.01f)

        // Pulling right from Left desk spawns right beside Left desk (still on left half, never jumping to far right!)
        val leftDesk = ShowcaseSpaceMath.defaultDeskPose(com.mosenro.one.lab.office.DeskPane.LEFT)
        val pulledFromLeft = ShowcaseSpaceMath.spawnPoseForPull(leftDesk, "right", 0)
        assertTrue(pulledFromLeft.x > leftDesk.x && pulledFromLeft.x < 0f)
        assertTrue(pulledFromLeft.z > leftDesk.z)

        // Pulling left from Right desk spawns right beside Right desk (still on right half!)
        val rightDesk = ShowcaseSpaceMath.defaultDeskPose(com.mosenro.one.lab.office.DeskPane.RIGHT)
        val pulledFromRight = ShowcaseSpaceMath.spawnPoseForPull(rightDesk, "left", 0)
        assertTrue(pulledFromRight.x < rightDesk.x && pulledFromRight.x > 0f)
        assertTrue(pulledFromRight.z > rightDesk.z)

        // Pulling right from Center desk spawns on the right side of Center; pulling left spawns on the left!
        val centerDesk = ShowcaseSpaceMath.defaultDeskPose(com.mosenro.one.lab.office.DeskPane.CENTER)
        assertTrue(ShowcaseSpaceMath.spawnPoseForPull(centerDesk, "right", 0).x > 0.2f)
        assertTrue(ShowcaseSpaceMath.spawnPoseForPull(centerDesk, "left", 0).x < -0.2f)
    }
}
