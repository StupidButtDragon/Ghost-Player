package org.imdtv.iptvtv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.EpgLinkEntity
import org.imdtv.iptvtv.data.db.EpgSourceEntity
import org.imdtv.iptvtv.data.db.ORIGIN_EPGSHARE
import org.imdtv.iptvtv.data.db.ProgrammeEntity
import org.imdtv.iptvtv.data.db.insertTestProvider
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.settings.SettingsGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The guide's buttons and the TV guide settings, in the real activity, with the remote alone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class GuideControlsTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var app: IptvApp
    private lateinit var vm: AppViewModel
    private lateinit var live: LiveViewModel
    private lateinit var s: ActivityScenario<MainActivity>
    private val hour = 3_600_000L

    private fun key(k: List<Key>) = k.forEach { rule.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(it) }; rule.waitForIdle() }
    private fun onFocus(text: String) = rule.onAllNodes(isFocused() and (hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true)))).fetchSemanticsNodes().isNotEmpty()
    private fun wait(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 12_000
        while (!done()) {
            if (System.currentTimeMillis() > end) throw AssertionError("no: $what; on ${vm.stack.value}; focus " + rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { n -> n.config.map { "$it" }.filter { x -> "Text" in x } + n.children.flatMap { c -> c.config.map { "$it" }.filter { x -> x.startsWith("Text") } } })
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(20)
        }
        rule.waitForIdle()
    }
    private fun waitFocus(text: String) = wait("focus on $text") { onFocus(text) }

    private fun start(openSource: Int = 5) {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        app = androidx.test.core.app.ApplicationProvider.getApplicationContext()
        // A TV box that had the app before it could ask TV or phone: it stays a TV, without a question.
        org.robolectric.Shadows.shadowOf(app.packageManager).setSystemFeature("android.hardware.touchscreen", false)
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        val c = app.container
        runBlocking {
            c.settings.update { it.copy(homeOn = false) }
            val p = c.db.insertTestProvider(); c.providerRepository.setActive(p)
            c.db.categoryDao().upsert(listOf(CategoryEntity(providerId = p, kind = Kind.LIVE, remoteId = "1", name = "UK Entertainment")))
            val cat = c.db.categoryDao().allKinds(p).single().id
            c.db.channelDao().upsert((1..12).map { ChannelEntity(providerId = p, categoryId = cat, remoteId = "$it", name = "Channel $it", logo = null, number = it, tvgId = "c$it", streamUrl = "http://h/$it") })
            val src = c.db.epgDao().insertSource(EpgSourceEntity(providerId = p, url = "http://guide.example/epg.xml", priority = 0, name = "My Guide", lastStatus = "OK · 12:04 · 229k programmes", lastFetched = System.currentTimeMillis()))
            c.db.epgDao().insertSource(EpgSourceEntity(providerId = p, url = "http://bad.example/epg.xml", priority = 1, lastStatus = "Unable to resolve host"))
            repeat(openSource) { c.db.epgDao().insertSource(EpgSourceEntity(providerId = p, url = "http://os.example/$it", priority = 10 + it, name = "UK$it", origin = ORIGIN_EPGSHARE)) }
            val ids = c.db.channelDao().shownForGuide(p).sortedBy { it.number }
            c.db.epgDao().upsertLinks(ids.map { EpgLinkEntity(it.id, src, it.tvgId!!, manual = true) })
            val from = System.currentTimeMillis() / hour * hour - 2 * hour
            c.db.programmeDao().insertAll(ids.flatMap { ch -> (0 until 75).map { h -> ProgrammeEntity(sourceId = src, epgChannelKey = ProgrammeEntity.key(src, ch.tvgId!!), start = from + h * hour, stop = from + (h + 1) * hour, title = "Show $h", desc = "About show $h", episodeNum = null, icon = null) } })
        }
        s = ActivityScenario.launch(MainActivity::class.java)
        s.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java]; live = ViewModelProvider(it)[LiveViewModel::class.java] }
        wait("state") { vm.stack.value.last() == Screen.Live }
    }

    /** One session, as at home (a second activity in one test process shares Android's static executors with the first). */
    @Test fun guideThenSettings() { start(); theGuidesButtons(); aGuidesRowOpensEverythingAboutIt() }

    private fun theGuidesButtons() {
        wait("state") { live.programmes.value.isNotEmpty() && live.entry.value != null }
        waitFocus("Channel 1")
        key(listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionUp, Key.DirectionUp, Key.DirectionUp))
        rule.waitForIdle()
        val order = mutableListOf<String>()
        listOf("UK Entertainment", "Today ▾", "Now", "Sort By").forEach { t -> if (onFocus(t)) order += t }
        assertTrue("Up from the first channel reaches the buttons", order.isNotEmpty())
        repeat(4) { if (!onFocus("UK Entertainment")) key(listOf(Key.DirectionLeft)) }
        waitFocus("UK Entertainment"); key(listOf(Key.DirectionRight)); waitFocus("Today ▾")
        key(listOf(Key.DirectionCenter)); waitFocus("Today"); wait("state") { rule.onAllNodes(hasText("Tomorrow")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        key(listOf(Key.DirectionDown, Key.DirectionCenter))
        wait("state") { live.cursor.value != null }
        waitFocus("Channel 1")
        assertEquals("tomorrow at this time", 24.0, (live.cursor.value!! - System.currentTimeMillis()) / hour.toDouble(), 1.1)
        wait("state") { rule.onAllNodes(hasText("Tomorrow ▾")).fetchSemanticsNodes().isNotEmpty() }
        key(listOf(Key.DirectionUp)); repeat(4) { if (!onFocus("UK Entertainment")) key(listOf(Key.DirectionLeft)) }
        key(listOf(Key.DirectionRight, Key.DirectionRight)); waitFocus("Now"); key(listOf(Key.DirectionCenter))
        wait("state") { live.cursor.value == null }
        waitFocus("Channel 1")
        // The menu is still one step above the buttons.
        key(listOf(Key.DirectionUp, Key.DirectionUp)); assertTrue("the top menu", rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() && !onFocus("Now") && !onFocus("Channel 1"))
        key(listOf(Key.DirectionDown, Key.DirectionDown)); waitFocus("Channel 1")
    }

    private fun aGuidesRowOpensEverythingAboutIt() {
        s.onActivity { vm.openSettings(SettingsGroup.EPG) }
        waitFocus("Update Now")
        repeat(8) { if (!onFocus("My Guide")) key(listOf(Key.DirectionDown)) }
        waitFocus("My Guide"); assertTrue(onFocus("Channels using it: 12")); assertTrue(onFocus("Working"))
        key(listOf(Key.DirectionCenter)); waitFocus("Turn Off")
        key(listOf(Key.DirectionDown)); key(listOf(Key.DirectionCenter)); waitFocus("0:00"); key(listOf(Key.DirectionDown, Key.DirectionCenter))
        waitFocus("Time Offset: +0:15")
        key(listOf(Key.DirectionDown)); waitFocus("The last update failed")
        key(listOf(Key.DirectionCenter)); waitFocus("Turn Off")
        repeat(3) { key(listOf(Key.DirectionDown)) }; key(listOf(Key.DirectionCenter)); waitFocus("Cancel")
        key(listOf(Key.DirectionDown, Key.DirectionCenter)); waitFocus("Add a Guide")
        wait("state") { runBlocking { app.container.db.epgDao().sources(app.container.providerRepository.activeProviderId.first()!!) }.none { it.url.contains("bad.") } }
        repeat(9) { if (!onFocus("Open-Source")) key(listOf(Key.DirectionDown)) }
        waitFocus("Open-Source"); key(listOf(Key.DirectionCenter, Key.DirectionDown)); waitFocus("UK0")
        repeat(20) { if (!onFocus("More Guide Settings")) key(listOf(Key.DirectionDown)) }
        key(listOf(Key.DirectionCenter)); waitFocus("Background Updates")
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFocus("More Guide Settings")
        assertNull(live.cursor.value)
    }
}
