package org.imdtv.iptvtv.ui.settings

import org.imdtv.iptvtv.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportRowTest {
    /** The GPL credit to the original app stays. */
    @Test fun creditsTheOriginal() = assertEquals("github.com/majorleeevil/imd-tv", UPSTREAM_LABEL)

    /** The invite is typed or scanned as it stands: capitals matter. */
    @Test fun supportChat() = assertEquals("cipherline.chat/invite/9FinayOsUBw", SUPPORT_LABEL)

    /** Empty (updates off) or this app's own repo: the original's APKs are another app and can't update this one. */
    @Test fun updatesNeverComeFromTheOriginal() {
        val repo = BuildConfig.UPDATE_REPO
        assertTrue(repo, repo.isEmpty() || Regex("[\\w.-]+/[\\w.-]+").matches(repo))
        assertTrue(repo, !repo.equals("majorleeevil/imd-tv", ignoreCase = true))
    }
}
