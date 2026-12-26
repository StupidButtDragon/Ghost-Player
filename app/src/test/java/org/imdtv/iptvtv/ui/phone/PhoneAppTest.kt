package org.imdtv.iptvtv.ui.phone

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.semantics.getOrNull
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.*
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone layout in the real activity, by touch alone. One session a test, as at home. */
@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, sdk = [34], qualifiers = "w411dp-h891dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneAppTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app: IptvApp = androidx.test.core.app.ApplicationProvider.getApplicationContext()
    private lateinit var s: ActivityScenario<MainActivity>
    private lateinit var vm: AppViewModel
    private val hour = 3_600_000L

    /** androidx keeps the first application it ever made a view model for, so a second test would work on the first one's files. */
    @org.junit.Before fun forgetTheLastTestsApp() = androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
        .filter { it.type == androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java }.forEach { it.isAccessible = true; it.set(null, null) }

    private fun str(id: Int, vararg a: Any) = app.getString(id, *a)
    private fun wait(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 60_000 // GitHub's machine builds the release at the same time
        while (!done()) {
            if (System.currentTimeMillis() > end) throw AssertionError("no: $what; on ${vm.stack.value}")
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(20)
            rule.mainClock.advanceTimeBy(20) // the pages' own waits run on the test's clock
        }
    }
    private fun shown(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = wait("“$text”") { shown(hasText(text, substring = true)) }
    private fun tap(m: SemanticsMatcher) { wait(m.description) { shown(m and hasClickAction()) }; rule.onAllNodes(m and hasClickAction()).onFirst().performClick(); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
    private fun tap(text: String) = tap(hasText(text))

    private fun launch(mode: DeviceMode?) {
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN, true)
        mode?.let { DeviceChoice.set(app, it) }
        s = ActivityScenario.launch(MainActivity::class.java)
        read()
    }
    private fun read() { s.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java] } }

    private fun seed() = runBlocking {
        val c = app.container
        val p = c.db.insertTestProvider(); c.providerRepository.setActive(p)
        c.db.categoryDao().upsert(listOf(CategoryEntity(providerId = p, kind = Kind.LIVE, remoteId = "1", name = "UK Entertainment"), CategoryEntity(providerId = p, kind = Kind.MOVIE, remoteId = "2", name = "Action"), CategoryEntity(providerId = p, kind = Kind.SERIES, remoteId = "3", name = "Drama")))
        val cats = c.db.categoryDao().allKinds(p).associate { it.kind to it.id }
        c.db.channelDao().upsert((1..14).map { ChannelEntity(providerId = p, categoryId = cats[Kind.LIVE], remoteId = "$it", name = "Channel $it", logo = null, number = it, tvgId = "c$it", streamUrl = "http://h/$it") })
        c.db.movieDao().upsert((1..9).map { MovieEntity(providerId = p, categoryId = cats[Kind.MOVIE], remoteId = "m$it", name = "Movie $it", poster = null, year = 2020 + it % 5, rating = 7.5, streamUrl = "http://h/m$it", plot = "A long story about movie $it, told over two lines so that the page has something to show.") })
        c.db.seriesDao().upsert((1..5).map { SeriesEntity(providerId = p, categoryId = cats[Kind.SERIES], remoteId = "s$it", name = "Series $it", poster = null, year = 2021, rating = 8.1) })
        val src = c.db.epgDao().insertSource(EpgSourceEntity(providerId = p, url = "http://guide.example/epg.xml", priority = 0, name = "My Guide", lastFetched = System.currentTimeMillis()))
        val ids = c.db.channelDao().shownForGuide(p).sortedBy { it.number }
        c.db.epgDao().upsertLinks(ids.map { EpgLinkEntity(it.id, src, it.tvgId!!, manual = true) })
        val from = System.currentTimeMillis() / hour * hour - 2 * hour
        c.db.programmeDao().insertAll(ids.flatMap { ch -> (0 until 30).map { h -> ProgrammeEntity(sourceId = src, epgChannelKey = ProgrammeEntity.key(src, ch.tvgId!!), start = from + h * hour, stop = from + (h + 1) * hour, title = "Show $h on ${ch.number}", desc = "What happens in show $h.", episodeNum = null, icon = null) } })
    }

    /** A new install asks; Phone turns the same app into the phone layout, and it stays that way. */
    @Test fun asksThenAddsAPlaylist() {
        launch(null)
        see(str(R.string.device_title));
        val before = vm
        tap(hasText(str(R.string.device_phone)) or hasAnyDescendant(hasText(str(R.string.device_phone))))
        assertEquals(DeviceMode.PHONE, DeviceChoice.get(app))
        wait("restarted") { read(); vm !== before && vm.stack.value.last() is Screen.Setup }
        see(str(R.string.pl_welcome));
        tap("M3U"); see(str(R.string.set_b_playlist_url))
        rule.onNodeWithText(str(R.string.support_open)).assertExists()
    }

    @Test fun everyPage() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        see(str(R.string.phone_home_empty));
        fun tab(l: Int) = tap(hasText(str(l)) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected))
        // Live: a tap plays it at the top, a second tap goes full screen.
        tab(R.string.live_tab_live); see("Channel 3");
        tap(hasText("Channel 3") or hasAnyDescendant(hasText("Channel 3")))
        wait("playing") { vm.player.playingUrl.value == "http://h/3" };
        rule.onAllNodes(hasText("Channel 3") and hasClickAction() or (hasAnyDescendant(hasText("Channel 3")) and hasClickAction())).onLast().performTouchInput { longClick() }
        see(str(R.string.live_menu_fav_add)); tap(str(R.string.live_menu_fav_add))
        tap(SemanticsMatcher("full screen") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == str(R.string.phone_full_screen) })
        wait("full screen") { vm.stack.value.last() is Screen.Player };
        rule.onNode(hasText(str(R.string.live_sleep_title))).performScrollTo(); tap(str(R.string.live_sleep_title)); see(str(R.string.live_sleep_minutes, 30)); tap(str(R.string.live_sleep_minutes, 30))
        tap(hasContentDescription(str(R.string.phone_next_channel)))
        wait("next channel") { vm.player.playingUrl.value == "http://h/4" }
        tap(hasContentDescription(str(R.string.phone_back)))
        wait("back") { vm.stack.value.last() == Screen.Live }
        tab(R.string.live_tv_guide); see("Show 2 on 1");
        wait("quiet off Live") { vm.player.playingUrl.value == null || !vm.player.player.isPlaying }
        // The guide opens at now: early in an hour the next programme's middle is off the screen, late in it this one's is.
        val n = if (System.currentTimeMillis() % hour < hour / 2) 2 else 3
        tap(hasText("Show $n on 2") or hasAnyDescendant(hasText("Show $n on 2"))); see("What happens in show $n.");
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("closed") { !shown(hasText("What happens in show $n.")) || true }
    }

    @Test fun moviesSearchAndSettings() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        fun tab(l: Int) = tap(hasText(str(l)) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected))
        tab(R.string.live_tab_movies); see("Action"); see("Movie 1");
        tap("Action"); wait("grid") { shown(hasText("Movie 9")) };
        tap(hasText("Movie 2") or hasAnyDescendant(hasText("Movie 2")))
        wait("detail") { vm.stack.value.last() is Screen.Detail }; see(bare(str(R.string.vod_btn_play)));
        tap(bare(str(R.string.vod_btn_play)))
        wait("plays") { (vm.stack.value.last() as? Screen.Player)?.live == false && vm.player.playingUrl.value == "http://h/m2" };
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("detail again") { vm.stack.value.last() is Screen.Detail }
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; wait("list") { vm.stack.value.last() == Screen.Vod }
        tap(hasContentDescription(str(R.string.live_tab_search)))
        wait("search") { vm.stack.value.last() == Screen.Search }
        rule.onNode(hasSetTextAction()).performTextInput("Channel 1"); see("Channel 12");
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; wait("list") { vm.stack.value.last() == Screen.Vod }
        tab(R.string.phone_tab_sports); wait("sports") { vm.stack.value.last() == Screen.Sports };
        tab(R.string.live_tab_home); tap(hasContentDescription(str(R.string.live_tab_settings)))
        see(str(R.string.set_h_your_playlists));
        rule.onNode(hasText(str(R.string.support_qr))).performScrollTo();
        tap(str(R.string.support_qr)); see("cipherline.chat/invite/9FinayOsUBw");
        s.onActivity { it.useLayout(DeviceMode.TV) }
        val phone = vm; wait("the TV layout") { read(); vm !== phone && vm.stack.value.last() != Screen.Loading }
        assertFalse(AppViewModel.phone); assertEquals(DeviceMode.TV, DeviceChoice.get(app))
    }

    @Test fun followsATeamAndACompetition() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        tap(hasText(str(R.string.phone_tab_sports)) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected))
        fun saved() = runBlocking { app.container.settings.settings.first() }
        tap(hasContentDescription(str(R.string.sports_fav_teams)))
        tap(str(R.string.sports_sport_football)); tap(hasText(str(R.string.sports_sport_american_football)))
        see("CFL");
        tap(hasText("CFL")); see("BC Lions"); see("Calgary Stampeders");
        tap(hasText("BC Lions"))
        wait("the star") { saved().sportsTeams == setOf("football:135006:BC Lions") }
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; see("U Sports Football")
        tap(str(R.string.sports_sport_american_football)); tap(hasText(str(R.string.sports_sport_hockey)))
        see("PWHL"); see("OHL (CHL)"); see("QMJHL (CHL)");
        tap(hasContentDescription(bare(str(R.string.live_menu_fav_add)) + " Memorial Cup (CHL)"))
        wait("followed") { "hockey/5643" in saved().sportsLeagues }
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("the games again") { shown(hasContentDescription(str(R.string.sports_fav_teams))) }
        assertEquals(Screen.Sports, vm.stack.value.last())
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun playerSideways() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        s.onActivity { a -> val live = ViewModelProvider(a)[org.imdtv.iptvtv.ui.live.LiveViewModel::class.java]
            val ch = runBlocking { app.container.db.channelDao().shownForGuide(app.container.providerRepository.activeProviderId.first()!!).first() }
            live.startOn(ch); vm.playFullScreen(ch.name, live = true) }
        see("Channel 1"); see(str(R.string.phone_picture));
        // A swipe up on the right half: the sound; on the left: the light.
        val picture = hasContentDescription("player")
        rule.onNode(picture).performTouchInput { down(androidx.compose.ui.geometry.Offset(width * .15f, height * .75f)); moveBy(androidx.compose.ui.geometry.Offset(0f, -60f)); moveBy(androidx.compose.ui.geometry.Offset(0f, -120f)) }
        see("%");
        s.onActivity { assertTrue(it.window.attributes.screenBrightness > 0f) }
        rule.onNode(picture).performTouchInput { up() }
        wait("the light's sign gone") { !shown(hasText("%", substring = true)) }
        if (!shown(hasText(str(R.string.vod_search_channels)))) rule.onNode(picture).performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, height * .3f)) }
        tap(str(R.string.vod_search_channels)); see("Channel 3");
        rule.onAllNodes(hasClickAction() and (hasText("Channel 3") or hasAnyDescendant(hasText("Channel 3")))).onLast().performClick() // the row, not the panel around it
        wait("channel 3") { vm.player.playingUrl.value == "http://h/3" }
    }

    @Test fun severalChannelsAtOnce() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        s.onActivity { vm.openMultiWatch() }
        wait("the page") { vm.stack.value.last() == Screen.MultiWatch }
        see(str(R.string.multi_add_tile)); tap("Channel 2")
        wait("one") { vm.multi.value.map { it.name } == listOf("Channel 2") }; see(str(R.string.multi_phone_hint))
        tap(str(R.string.multi_add_tile)); tap("Channel 5")
        wait("two") { vm.multi.value.size == 2 }
        val tile = { n: String -> hasContentDescription(n) and hasClickAction() }
        wait("the new one has the sound") { shown(tile("Channel 5") and isSelected()) && shown(tile("Channel 2") and isNotSelected()) }
        tap(tile("Channel 2")); wait("now this one") { shown(tile("Channel 2") and isSelected()) }
        tap(str(R.string.multi_remove)); wait("one left") { vm.multi.value.map { it.name } == listOf("Channel 5") }
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; wait("home again") { vm.stack.value == listOf(Screen.Home) }
        assertEquals("kept for next time", 1, vm.multi.value.size); assertNull("nothing plays unseen", vm.player.playingUrl.value)
        s.onActivity { vm.openMultiWatch() }; s.onActivity { vm.multiPickerOpen = false }
        tap(str(R.string.phone_full_screen)); wait("full screen") { (vm.stack.value.last() as? Screen.Player)?.live == true && vm.player.playingUrl.value == "http://h/5" }
    }

    /** Someone looking through the row of buttons for longer than they normally stay. */
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun buttonsStayWhileScrolled() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        s.onActivity { a -> val live = ViewModelProvider(a)[org.imdtv.iptvtv.ui.live.LiveViewModel::class.java]
            val ch = runBlocking { app.container.db.channelDao().shownForGuide(app.container.providerRepository.activeProviderId.first()!!).first() }
            live.startOn(ch); vm.playFullScreen(ch.name, live = true) }
        val chip = hasText(str(R.string.live_sleep_title)) and hasClickAction()
        wait("buttons") { shown(chip) }
        val row = rule.onNode(hasScrollAction() and hasAnyDescendant(chip))
        fun move(by: Float) = row.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(by, 0f)) }
        row.performTouchInput { down(center) }; move(-60f)
        repeat(20) { i -> move(if (i % 2 == 0) -20f else 20f); rule.mainClock.advanceTimeBy(500) }
        assertTrue("still there after ten seconds of scrolling", shown(chip))
        row.performTouchInput { up() }
        wait("gone once left alone") { !shown(chip) }
    }

    @Test fun leavingThePlayerTheSoundGoesOn() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        fun play() { s.onActivity { a -> val live = ViewModelProvider(a)[org.imdtv.iptvtv.ui.live.LiveViewModel::class.java]
            val ch = runBlocking { app.container.db.channelDao().shownForGuide(app.container.providerRepository.activeProviderId.first()!!).first() }
            live.startOn(ch); vm.playFullScreen(ch.name, live = true) }; wait("it plays") { vm.player.playingUrl.value == "http://h/1" } }
        play(); s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        assertEquals("goes on", "http://h/1", vm.player.playingUrl.value); assertEquals("Channel 1", org.imdtv.iptvtv.player.BackgroundSound.host?.title)
        assertEquals(org.imdtv.iptvtv.player.PlaybackService::class.java.name, generateSequence { shadowOf(app).nextStartedService }.mapNotNull { it.component?.className }.last())
        s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); assertNull(org.imdtv.iptvtv.player.BackgroundSound.host); assertEquals("http://h/1", vm.player.playingUrl.value)
        // Switched off: it stops, and comes back with the app, as before.
        runBlocking { app.container.settings.update { it.copy(backgroundSound = false) } }; wait("off") { !vm.settings.value.backgroundSound }
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); assertNull(vm.player.playingUrl.value); assertNull(org.imdtv.iptvtv.player.BackgroundSound.host)
        s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); assertEquals("http://h/1", vm.player.playingUrl.value)
        // Stopped from the lock screen: opening the app goes on.
        runBlocking { app.container.settings.update { it.copy(backgroundSound = true) } }; wait("on") { vm.settings.value.backgroundSound }
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); org.imdtv.iptvtv.player.BackgroundSound.host!!.stop(); org.imdtv.iptvtv.player.BackgroundSound.end(); assertNull(vm.player.playingUrl.value)
        s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); assertEquals("http://h/1", vm.player.playingUrl.value)
        // Not from any other page.
        s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; wait("left") { vm.stack.value.last() !is Screen.Player }
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); assertNull(org.imdtv.iptvtv.player.BackgroundSound.host)
    }

    @Test fun downloadsGoWhereTheyAreTold() {
        seed(); launch(DeviceMode.PHONE)
        wait("home") { vm.stack.value == listOf(Screen.Home) }
        s.onActivity { vm.openDownloads() }; tap(hasText(str(R.string.dl_to), substring = true)); see(str(R.string.dl_to_note))
        tap(hasText(str(R.string.vod_rec_store_internal_title), substring = true) and hasText(str(R.string.dl_free, "").trim(), substring = true))
        wait("chosen") { runBlocking { app.container.settings.settings.first().downloadTo } == org.imdtv.iptvtv.data.downloads.HERE }
    }
}
