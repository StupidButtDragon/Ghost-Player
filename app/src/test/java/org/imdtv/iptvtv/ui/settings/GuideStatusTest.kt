package org.imdtv.iptvtv.ui.settings

import org.imdtv.iptvtv.data.db.EpgSourceEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideStatusTest {
    private fun src(url: String, status: String?) = EpgSourceEntity(providerId = 1, url = url, priority = 0, lastStatus = status)

    @Test fun errorOfAGuideSwitchedOffIsNotShown() {
        val all = listOf(src("a", "OK · 16:48 · 103k programmes"), src("b", "Unable to resolve host"))
        assertEquals("Unable to resolve host", guideStatus(all))
        assertEquals("OK · 16:48 · 103k programmes", guideStatus(all, off = setOf("b")))
    }

    @Test fun aGuidesRowSaysHowItIsDoing() {
        assertEquals(GuideRowState.NEW, guideRowState(src("a", null), emptySet()))
        assertEquals(GuideRowState.OK, guideRowState(src("a", "OK · 16:48 · 103k programmes"), emptySet()))
        assertEquals(GuideRowState.BAD, guideRowState(src("a", "HTTP 404"), emptySet()))
        assertEquals(GuideRowState.OFF, guideRowState(src("a", "HTTP 404"), setOf("a")))
        assertEquals("16:48 · 103k programmes", guideDetail("OK · 16:48 · 103k programmes"))
    }
}
