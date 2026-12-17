package com.mosenro.one.lab.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class OfficeBackdropTest {
    @Test fun missingUnknownOrPathLikeSettingsCannotLoadExternalTextures() {
        for (value in listOf(null, "", "unknown", "file:///external.jpg", "../other.jpg")) {
            assertEquals(OfficeBackdrop.FOREST, OfficeBackdrop.fromSaved(value))
        }
        assertEquals(OfficeBackdrop.STUDIO, OfficeBackdrop.fromSaved("STUDIO"))
        assertEquals("environments/poly-haven-studio-8k.jpg", OfficeBackdrop.STUDIO.asset)
    }
}
