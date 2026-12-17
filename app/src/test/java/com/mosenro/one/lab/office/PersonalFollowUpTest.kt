package com.mosenro.one.lab.office

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class PersonalFollowUpTest {
    private val day = LocalDate.of(2026, 12, 14)
    private val key = "1234abcd".repeat(8)
    private val note = PersonalAgenda().add("原意", null, sourceKey = key)
    private val idea = note.entries.single()
    private val plan = idea.copy(date = day, at = LocalTime.of(9, 15))

    @Test fun upgradeRetainsAnOldUntimedRecordWithoutCreatingAnAlarm() {
        val old = """[{"id":"${idea.id}","date":"$day","text":"原意","finished":false}]"""
        val agenda = PersonalAgenda.decode(old)
        assertEquals(idea.copy(sourceKey = null, date = day), agenda.entries.single())
        assertEquals("", agenda.alert(day.atTime(20, 30)))
        assertEquals(agenda, PersonalAgenda.decode(agenda.encode()))
    }

    @Test fun conversionRescheduleAndRestorationRetainOneReference() {
        val a = PersonalAgenda.decode(note.encode()).update(plan)
        val b = a.update(plan.copy(date = day.plusDays(1), finished = true))
        assertEquals(key, PersonalAgenda.decode(b.encode()).entries.single().sourceKey)
        assertEquals(idea.id, b.filtered(AgendaFilter.DONE, day).single().id)
        assertTrue(b.filtered(AgendaFilter.TOMORROW, day).isEmpty())
        assertEquals(a, b.update(plan))
        assertEquals("", b.alert(day.plusDays(1).atTime(9, 15)))
    }

    @Test fun ambiguousTimesOrCorruptReferencesCannotSilentlyDowngrade() {
        assertEquals(plan.at, PersonalEntry.parseTime(" 9：15 "))
        assertEquals(LocalTime.MIDNIGHT, PersonalEntry.parseTime("00:00"))
        for (raw in listOf("9:5", "24:00", "10:60", "15:00:05", "9", "")) {
            assertNull(PersonalEntry.parseTime(raw))
        }
        assertTrue(runCatching { idea.copy(at = plan.at) }.isFailure)
        assertTrue(runCatching { plan.copy(at = LocalTime.of(1, 2, 3)) }.isFailure)
        val valid = note.update(plan).encode()
        for (bad in listOf(valid.replace(key, "secret"), valid.replace("09:15", "24:00"))) {
            assertTrue(runCatching { PersonalAgenda.decode(bad) }.isFailure)
        }
    }

    @Test fun rangeSortAndRolloverSeparateIdeasClosedDaysAndUntimedPlans() {
        val agenda = note.add("无时间", day).add("明天", day.plusDays(1), LocalTime.of(0, 10))
            .add("下午", day, LocalTime.NOON).add("昨天", day.minusDays(1)).add("上午", day, LocalTime.of(9, 0))
        fun list(filter: AgendaFilter, today: LocalDate = day) = agenda.filtered(filter, today).map { it.text }
        assertEquals(listOf("上午", "下午", "无时间"), list(AgendaFilter.TODAY))
        assertEquals(listOf("昨天"), list(AgendaFilter.EARLIER))
        assertEquals(listOf("明天"), list(AgendaFilter.TOMORROW))
        assertEquals(listOf("昨天", "上午", "下午", "无时间", "明天"), list(AgendaFilter.ALL))
        assertEquals(4, list(AgendaFilter.EARLIER, day.plusDays(1)).size)
        assertEquals("本机 · 到点 2 项 · 30 分钟内 1 项", agenda.alert(day.atTime(23, 40)))
        assertEquals("本机 · 30 分钟内 1 项", agenda.alert(day.plusDays(1).atStartOfDay()))
        assertEquals("本机 · 到点 1 项", agenda.alert(day.plusDays(1).atTime(0, 10)))
    }

    @Test fun noticeUsesDeviceTimeAndNeverIncludesNoteOrResource() {
        val agenda = note.update(plan)
        assertEquals("", agenda.alert(day.atTime(8, 44)))
        assertEquals("本机 · 30 分钟内 1 项", agenda.alert(day.atTime(8, 45)))
        assertEquals("本机 · 到点 1 项", agenda.alert(day.atTime(9, 15)))
        assertEquals("", agenda.alert(day.plusDays(1).atStartOfDay()))
    }

    @Test fun repeatedSuccessfulPollKeepsOnlyStillVisibleNewReceipts() {
        val now = setOf("history", "added")
        val delta = InboxDelta.observe(setOf("history"), now)
        val alert = delta.pending(emptySet(), now)
        val repeat = InboxDelta.observe(delta.known, now)
        assertEquals(setOf("added"), repeat.pending(alert, now))
        assertTrue(repeat.pending(emptySet(), now).isEmpty())
        assertTrue(repeat.pending(alert, setOf("history")).isEmpty())
    }
}
