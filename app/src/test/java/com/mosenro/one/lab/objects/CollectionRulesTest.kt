package com.mosenro.one.lab.objects

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CollectionRulesTest {
    private fun report(id: String, issuer: String = "https://approved.example", refId: String = id) =
        SpatialObject(id, ObjectKind.REPORT, id, ResourceRef("reports", refId, "2", Provenance.AUTHORIZED, issuer = issuer))

    private val initial = ObjectLayout.initial().let { base ->
        val reports = listOf(report("a"), report("b"), report("c"), report("other", "https://different.example"),
            report("duplicate", refId = "a"))
        base.copy(objects = base.objects + reports.associateBy { it.id },
            poses = base.poses + reports.mapIndexed { n, it -> it.id to ObjectPose(n * .3f, 1.5f, -1f) })
    }

    @Test fun combineThreeWithOneSourceThenMoveExtractAndSplit() {
        val combined = requireNotNull(ObjectRules.batch(initial, listOf("a","b","c"), null) { "set" })
        assertEquals(3, combined.children("set").size)
        val read = ObjectStorage.decode(JSONObject(ObjectStorage.encode(combined).toString()))
        assertEquals(combined, read)
        val moved = read.moving("set", ObjectPose(.3f, 1.4f, -1.1f))
        val pair = requireNotNull(ObjectRules.extract(moved, "a", true))
        assertTrue(pair.visible("a"))
        assertEquals(2, pair.children("set").size)
        val separate = requireNotNull(ObjectRules.extract(pair, "b", true))
        assertTrue(separate.visible("b") && separate.visible("c") && !separate.visible("set"))
        assertEquals(initial.objects.getValue("c").reference, separate.objects.getValue("c").reference)
    }

    @Test fun rejectInvalidGroupsAndAllPartialDrops() {
        for (id in listOf("other","duplicate","missing","REPORT","a","FOLDER","BIN")) {
            assertNull(ObjectRules.batch(initial, listOf("a","b",id), null) { "set" })
        }
        assertNull(ObjectRules.batch(initial, listOf("a","FOLDER"), "BIN") { "bad" })
        assertNull(ObjectRules.batch(initial, listOf("a","a"), "BIN") { "bad" })
        assertTrue(initial.relationships.isEmpty())
        val filed = requireNotNull(ObjectRules.batch(initial, listOf("a","b"), "FOLDER") { "bad" })
        assertEquals(2, filed.children("FOLDER").size)
    }

    @Test fun filedPairRetainsUnselectedReferenceAndNoEmptyGroup() {
        val pair = requireNotNull(ObjectRules.batch(initial, listOf("a","b"), null) { "set" })
        val filed = requireNotNull(ObjectRules.batch(pair, listOf("set"), "FOLDER") { "bad" })
        val extracted = requireNotNull(ObjectRules.extract(filed, "b", true))
        assertTrue(extracted.visible("b"))
        assertEquals(listOf("a"), extracted.children("FOLDER"))
        assertFalse(extracted.visible("set"))
        assertEquals(extracted, ObjectStorage.decode(ObjectStorage.encode(extracted)))
    }
}
