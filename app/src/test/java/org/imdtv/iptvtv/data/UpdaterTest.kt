package org.imdtv.iptvtv.data

import org.imdtv.iptvtv.data.update.isNewer
import org.imdtv.iptvtv.data.update.isOurApk
import org.imdtv.iptvtv.data.update.plainNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versions() {
        assertTrue(isNewer("v0.2.0", "0.1.0"))
        assertTrue(isNewer("v0.10.0", "0.9.5"))
        assertTrue(isNewer("1.1", "1.0.9"))
        assertFalse(isNewer("v0.1.0", "0.1.0"))
        assertFalse(isNewer("v0.1", "0.1.0"))
        assertFalse(isNewer("v0.0.9", "0.1.0"))
        assertFalse(isNewer("v0.2.0-beta", "0.2.0"))
        assertTrue(isNewer("v1.3.0", "1.3.0-beta1"))
        assertFalse(isNewer("v1.2.1", "1.3.0-beta1"))
        assertFalse(isNewer("v1.3.0-beta1", "1.3.0-beta1"))
    }

    @Test fun findsTheApkWithOrWithoutItsVersion() {
        listOf("ghost-cable-tv.apk", "ghost-cable-tv-1.0.2.apk", "ghost-cable-tv-v1.10.0.apk").forEach { assertTrue(it, isOurApk(it)) }
        listOf("imd-tv.apk", "ghost-cable-tv-source.zip", "ghost-cable-tv-1.0.2.apk.zip", "x-ghost-cable-tv.apk").forEach { assertFalse(it, isOurApk(it)) }
    }

    @Test fun notes() {
        assertEquals("What's new\nBulk hide channels\nSee the site", plainNotes("## What's new\n**Bulk hide** channels\nSee [the site](https://x)"))
    }

    @Test fun fullNotesAreNotCut() {
        val long = (1..100).joinToString("\n") { "- change $it" }
        assertEquals(long, plainNotes(long, max = Int.MAX_VALUE))
        assertTrue(plainNotes(long).endsWith("…"))
    }
}
