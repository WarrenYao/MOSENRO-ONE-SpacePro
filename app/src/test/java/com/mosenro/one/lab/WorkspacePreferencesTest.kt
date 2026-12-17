package com.mosenro.one.lab

import com.mosenro.one.lab.workspace.WorkspacePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspacePreferencesTest {
    @Test fun preservesChineseLabelAndHundredthDp() {
        val prefs = WorkspacePreferences.fromInput("  创始人工作区  ", "17.25")
        assertEquals(WorkspacePreferences("创始人工作区", 1725), prefs)
        assertEquals("17.25", prefs?.displayGap())
        assertEquals(5, WorkspacePreferences.fromInput("办公", "0,05")?.gapHundredths)
        assertEquals(12000, WorkspacePreferences.fromInput("办公", "120")?.gapHundredths)
    }

    @Test fun rejectsUnsupportedValues() {
        assertNull(WorkspacePreferences.fromInput("  ", "12"))
        assertNull(WorkspacePreferences.fromInput("办公室\n一号", "12"))
        assertNull(WorkspacePreferences.fromInput("办公", "120.01"))
        assertNull(WorkspacePreferences.fromInput("办公", "17.251"))
        assertNull(WorkspacePreferences.fromInput("办公", "1e2"))
        assertNull(WorkspacePreferences.fromInput("办公", "-1"))
    }
}
