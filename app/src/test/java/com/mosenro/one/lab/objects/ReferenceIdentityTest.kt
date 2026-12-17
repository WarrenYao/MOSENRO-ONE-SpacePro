package com.mosenro.one.lab.objects

import org.junit.Assert.*
import org.junit.Test

class ReferenceIdentityTest {
    private val first = ResourceRef("bridge002.rc", "X", "1", Provenance.AUTHORIZED,
        updatedAt = "2026-01-01T12:00:00Z", issuer = "https://primary.example")
    private val second = first.copy(id = "Y")
    private val pair = listOf(first, second)
    private fun layout(vararg refs: ResourceRef): ObjectLayout {
        val rows = refs.mapIndexed { n, ref -> SpatialObject("o$n", ObjectKind.BACKTEST, "企业原题", ref) }
        return ObjectLayout(rows.associateBy { it.id }, rows.associate { it.id to ObjectPose(0f, 1f, -1f) })
    }

    @Test fun compareRebindsMissingTimestampsAndIgnoresOtherIssuers() {
        val state = layout(second.copy(updatedAt = null), first.copy(issuer = "https://other.example"),
            first.copy(updatedAt = null))
        assertEquals(listOf("o2", "o0"), state.comparisonMembers(pair, state.objects.keys).map { it.id })
        assertTrue(state.comparisonMembers(pair, setOf("o1", "o0")).isEmpty())
    }

    @Test fun mixedVersionsAmbiguousInstancesOrSimulatedCopiesCannotReplaceRequestedMembers() {
        for (state in listOf(layout(first, second.copy(version = "2")), layout(first, first, second),
            layout(first, second.copy(provenance = Provenance.SIMULATED)), layout(first, second.copy(module = "other")))) {
            assertTrue(state.comparisonMembers(pair, state.objects.keys).isEmpty())
        }
        val mixed = listOf(first, second.copy(issuer = "https://other.example"))
        val state = layout(*mixed.toTypedArray())
        assertTrue(state.comparisonMembers(mixed, state.objects.keys).isEmpty())
    }

    @Test fun operationMessagesDoNotRetainBusinessOrRemoteFixtureTitles() {
        val state = layout(first, second.copy(provenance = Provenance.SIMULATED))
        assertEquals("业务引用", state.objects.getValue("o0").operationLabel())
        assertEquals("测试引用", state.objects.getValue("o1").operationLabel())
        assertEquals("文件夹", ObjectLayout.initial().objects.getValue("FOLDER").operationLabel())
    }
}
