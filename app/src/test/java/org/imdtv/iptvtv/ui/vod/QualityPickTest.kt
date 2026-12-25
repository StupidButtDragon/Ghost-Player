package org.imdtv.iptvtv.ui.vod

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.db.MovieEntity
import org.imdtv.iptvtv.data.db.insertTestProvider
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.settings.ThemeId
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The movie page over the app's own database: Play asks for the quality, and plays the version picked. */
@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, qualifiers = "w960dp-h540dp-xhdpi")
class QualityPickTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<IptvApp>()

    /** Runs what's posted to the main thread while waiting: the view model works there. */
    private fun until(done: () -> Boolean) = rule.waitUntil(10_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); done() }

    private fun open(vararg names: String): MutableList<String?> {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false) // as with a remote
        val started = mutableListOf<String?>()
        val first = runBlocking {
            val db = app.container.db
            val p = db.insertTestProvider()
            db.categoryDao().upsert(listOf(CategoryEntity(providerId = p, kind = Kind.MOVIE, remoteId = "c", name = "Films"),
                CategoryEntity(providerId = p, kind = Kind.MOVIE, remoteId = "h", name = "Hidden", hidden = true)))
            val cats = db.categoryDao().byRemoteIds(p, Kind.MOVIE).associate { it.remoteId to it.id }
            db.movieDao().upsert(names.mapIndexed { i, n -> MovieEntity(providerId = p, categoryId = cats[if (n.startsWith("!")) "h" else "c"], remoteId = "$i",
                name = n.removePrefix("!"), poster = null, year = null, rating = null, streamUrl = "http://x/${n.removePrefix("!")}") })
            db.movieDao().byProvider(p).first { it.remoteId == "0" }.item()
        }
        val vm = VodViewModel(app)
        rule.setContent { CompositionLocalProvider(LocalTheme provides themeOf(ThemeId.CELESTIAL_GLASS)) { VodDetailScreen(vm, first, onStart = { _, url, _, _, _ -> started += url }, onOpen = {}) } }
        until { vm.versions.value.isNotEmpty() }
        rule.onNodeWithText(app.getString(org.imdtv.iptvtv.R.string.vod_btn_play)).performClick()
        return started
    }

    @Test fun asksAndPlaysTheOnePicked() {
        val started = open("Dune (2021)", "4K - Dune (2021)", "Dune (2021) 4K DV", "!Dune (2021) 1080p", "Dune (1984) SD")
        until { rule.onAllNodesWithText("Choose quality", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        until { rule.onAllNodes(isFocused() and hasText("4K Dolby Vision")).fetchSemanticsNodes().isNotEmpty() } // the best one, ready for OK
        rule.onNodeWithText("4K").assertExists()
        rule.onNodeWithText("Standard (quality not listed)").assertExists()
        assertEquals(0, rule.onAllNodes(hasText("Full HD")).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("SD")).fetchSemanticsNodes().size)
        rule.onNodeWithText("4K Dolby Vision").performClick()
        until { started.isNotEmpty() }
        assertEquals(listOf<String?>("http://x/Dune (2021) 4K DV"), started)
    }

    @Test fun playsStraightAwayWithOneVersion() {
        val started = open("Dune (2021)", "Dune: Part Two (2024) 4K")
        until { started.isNotEmpty() }
        assertEquals(listOf<String?>("http://x/Dune (2021)"), started)
    }

    /** Playing the copy without a quality in its name teaches the app its size; the next time it must ask all the same. */
    @Test fun stillAsksAfterOneWasWatched() {
        app.getSharedPreferences("vod_heights", 0).edit().putInt("1:MOVIE:0", 1080).commit()
        open("Dune (2021)", "Dune (2021) FHD")
        assertEquals(1L, runBlocking { app.container.providerRepository.activeProviderId.let { app.container.db.providerDao().get(1)!!.id } })
        until { rule.onAllNodesWithText("Choose quality", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Full HD").assertExists()
        rule.onNodeWithText("Standard (quality not listed)").assertExists()
    }
}
