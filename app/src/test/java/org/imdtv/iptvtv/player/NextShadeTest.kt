package org.imdtv.iptvtv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class NextShadeTest {
    @Test fun sweepsOverTheLast10Seconds() {
        val len = 1_500_000L
        assertEquals(null, nextShade(len - 10_001, len))
        assertEquals(0f, nextShade(len - 10_000, len))
        assertEquals(.5f, nextShade(len - 5_000, len))
        assertEquals(1f, nextShade(len + 10, len))
        assertEquals(null, nextShade(60_000, 61_000)) // too short
        assertEquals(null, nextShade(0, Long.MIN_VALUE + 1)) // length unknown (C.TIME_UNSET)
    }
}
