package org.imdtv.iptvtv.ui

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.*
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.settings.ThemeId
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.vod.VodDetail
import org.imdtv.iptvtv.ui.vod.VodViewModel
import org.imdtv.iptvtv.ui.vod.detailKey
import org.imdtv.iptvtv.ui.vod.item
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** On Soon, Screen Off and Still Watching? in the real activity, with a remote on a TV and by touch on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class ExtrasTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app: IptvApp = androidx.test.core.app.ApplicationProvider.getApplicationContext()
    private lateinit var s: ActivityScenario<MainActivity>
    private lateinit var vm: AppViewModel; private lateinit var live: LiveViewModel; private lateinit var vod: VodViewModel
    private val min = 60_000L

    @Before fun forgetTheLastTestsApp() = ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
        .filter { it.type == ViewModelProvider.AndroidViewModelFactory::class.java }.forEach { it.isAccessible = true; it.set(null, null) }

    private fun str(id: Int, vararg a: Any) = app.getString(id, *a)
    private fun pass(ms: Long) { ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS); Thread.sleep(20); rule.mainClock.advanceTimeBy(ms) }
    private fun wait(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done()) { if (System.currentTimeMillis() > end) throw AssertionError("no: $what; on ${vm.stack.value}"); pass(20) }
    }
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = wait("“$text”") { shown(text) }
    private fun press(code: Int) { s.onActivity { it.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); it.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) }; pass(50) }
    private fun click(text: String) { see(text); rule.onAllNodes(hasClickAction() and (hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true)))).onLast().performClick(); pass(50) }

    private fun launch(mode: DeviceMode, theme: ThemeId = ThemeId.CELESTIAL_GLASS) {
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        runBlocking {
            val c = app.container
            c.settings.settings.first(); c.settings.update { it.copy(theme = theme) }
            val p = c.db.insertTestProvider(); c.providerRepository.setActive(p)
            c.db.categoryDao().upsert(listOf(CategoryEntity(providerId = p, kind = Kind.LIVE, remoteId = "1", name = "UK Entertainment"), CategoryEntity(providerId = p, kind = Kind.LIVE, remoteId = "2", name = "UK Movies")))
            val cats = c.db.categoryDao().allKinds(p).associate { it.remoteId to it.id }
            c.db.channelDao().upsert((1..4).map { ChannelEntity(providerId = p, categoryId = cats[if (it == 4) "2" else "1"], remoteId = "$it", name = "Channel $it", logo = null, number = it, tvgId = "c$it", streamUrl = "http://h/$it") })
            c.db.seriesDao().upsert(listOf(SeriesEntity(providerId = p, categoryId = null, remoteId = "s", name = "The Show", poster = null, year = 2021, rating = null)))
            val src = c.db.epgDao().insertSource(EpgSourceEntity(providerId = p, url = "http://guide.example/epg.xml", priority = 0, name = "My Guide", lastFetched = System.currentTimeMillis()))
            val chs = c.db.channelDao().shownForGuide(p).sortedBy { it.number }
            c.db.epgDao().upsertLinks(chs.map { EpgLinkEntity(it.id, src, it.tvgId!!, manual = true) })
            val now = System.currentTimeMillis()
            fun prog(n: Int, title: String, from: Int, to: Int) = ProgrammeEntity(sourceId = src, epgChannelKey = ProgrammeEntity.key(src, "c$n"), start = now + from * min, stop = now + to * min, title = title, desc = null, episodeNum = null, icon = null)
            c.db.programmeDao().insertAll(listOf(prog(1, "Started Lately", -5, 40), prog(1, "Coming Up", 40, 100), prog(2, "On For Ages", -90, 60), prog(3, "Tomorrow Show", 600, 660), prog(4, "Great Film", 20, 140)))
        }
        DeviceChoice.set(app, mode)
        s = ActivityScenario.launch(MainActivity::class.java)
        s.onActivity { a -> ViewModelProvider(a).let { vm = it[AppViewModel::class.java]; live = it[LiveViewModel::class.java]; vod = it[VodViewModel::class.java] } }
        wait("started") { vm.stack.value.last() != Screen.Loading }
    }
    private fun back() { s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; pass(50) }

    private fun onSoon() {
        val from = vm.stack.value
        s.onActivity { vm.openSoon() }
        wait("the page") { vm.stack.value == from + Screen.OnSoon }
        see("Started Lately"); see(str(R.string.soon_started, 5)); see("Coming Up"); see("Great Film"); see(str(R.string.soon_movies)); see(str(R.string.soon_shows))
        assertFalse(shown("On For Ages")); assertFalse(shown("Tomorrow Show"))
        click("Great Film"); see(str(R.string.live_menu_remind)) // not on yet: a reminder, not the channel
        assertEquals(Screen.OnSoon, vm.stack.value.last())
    }

    @Test fun onSoonOnATv() {
        launch(DeviceMode.TV); onSoon()
        click(str(R.string.live_menu_remind)); wait("closed") { !shown(str(R.string.live_menu_remind)) }
        click("Started Lately"); wait("plays") { vm.player.playingUrl.value == "http://h/1" && vm.stack.value.last() is Screen.Player }
        back(); wait("back on the page, quiet") { vm.stack.value.last() == Screen.OnSoon && vm.player.playingUrl.value == null }
        see("Started Lately"); back(); assertNotEquals(Screen.OnSoon, vm.stack.value.last())
        s.onActivity { vm.openSoon(); vm.openSoon() }; assertEquals(1, vm.stack.value.count { it == Screen.OnSoon })
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun onSoonOnAPhone() { launch(DeviceMode.PHONE); onSoon() }

    /** Themes with no Home and their own guides reach it too, and it opens in each. */
    @Test fun onSoonInAnotherTheme() { launch(DeviceMode.TV, ThemeId.CELESTIAL_RETRO); onSoon() }

    private fun play(n: Int) { val ch = runBlocking { app.container.db.channelDao().shownForGuide(app.container.providerRepository.activeProviderId.first()!!).single { it.number == n } }
        s.onActivity { live.startOn(ch); vm.playFullScreen(ch.name, live = true) }; wait("playing") { vm.player.playingUrl.value == "http://h/$n" } }

    @Test fun screenOffAndAnyButtonBack() {
        launch(DeviceMode.TV); play(2)
        s.onActivity { vm.player.screenOff.value = true }; see(str(R.string.off_hint))
        pass(4_500); wait("black") { !shown(str(R.string.off_hint)) }; assertTrue(vm.player.screenOff.value)
        press(KeyEvent.KEYCODE_VOLUME_UP); assertTrue("the volume leaves it off", vm.player.screenOff.value)
        press(KeyEvent.KEYCODE_BACK)
        assertFalse(vm.player.screenOff.value); assertTrue("Back only brought the picture back", vm.stack.value.last() is Screen.Player)
        s.onActivity { vm.player.screenOff.value = true }; press(KeyEvent.KEYCODE_CHANNEL_UP)
        assertFalse(vm.player.screenOff.value); assertEquals("http://h/2", vm.player.playingUrl.value)
        // Leaving the player never leaves it off.
        s.onActivity { vm.player.screenOff.value = true }; pass(50); s.onActivity { vm.back() }; wait("on again") { !vm.player.screenOff.value }
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun screenOffByTouch() {
        launch(DeviceMode.PHONE); play(2)
        see(str(R.string.off_title)); rule.onNode(hasText(str(R.string.off_title))).performScrollTo().performClick(); pass(50)
        assertTrue(vm.player.screenOff.value); see(str(R.string.off_hint_phone))
        s.onActivity { a -> assertTrue(a.window.attributes.screenBrightness in 0f..0.1f)
            fun touch(action: Int) = a.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, action, 100f, 100f, 0))
            touch(android.view.MotionEvent.ACTION_DOWN); touch(android.view.MotionEvent.ACTION_UP) }
        wait("the picture") { !vm.player.screenOff.value }; pass(50)
        s.onActivity { assertEquals(-1f, it.window.attributes.screenBrightness) }
    }

    private fun provider() = runBlocking { app.container.providerRepository.activeProviderId.first()!! }
    private fun show() = runBlocking { app.container.db.seriesDao().run { byIds(searchable(provider()).map { it.id }) }.single().item() }

    /** Put by on its page, then on Home and in its tab; a new episode shows in both until the page is opened. */
    private fun watchlist() {
        val series = show(); val dao = app.container.db.watchlistDao()
        fun eps(n: Int) = (1..n).map { Episode("e$it", 1, it, "Part $it", null, null, null, "http://h/e$it") }
        s.onActivity { vod.setKind(Kind.SERIES); vod.details.value = mapOf(series.detailKey to VodDetail(null, null, null, null, null, null, eps(3))); vm.open(series) }
        click(str(R.string.watchlist_add)); see(str(R.string.watchlist_in))
        wait("known up to the third") { runBlocking { dao.check(series.id)?.newest == episodeCode(1, 3) } }
        back(); wait("its row in the tab") { vod.categories.value.firstOrNull()?.category?.id == VodViewModel.WATCHLIST_ID }
        assertEquals(listOf(series.id), runBlocking { vod.inCategory(VodViewModel.WATCHLIST_ID) }.map { it.id })
        see(str(R.string.watchlist_title)); see("The Show")
        runBlocking { dao.setCheck(dao.check(series.id)!!.copy(newest = episodeCode(1, 4), newCount = 1, newFrom = episodeCode(1, 4), newAt = 5)) }
        wait("the new row") { vod.newEpisodes.value.size == 1 }; see(str(R.string.newep_row))
        s.onActivity { vm.open(series) }; pass(200); assertEquals("the page still has the old list", 1, vod.newEpisodes.value.size)
        s.onActivity { vod.details.value = mapOf(series.detailKey to VodDetail(null, null, null, null, null, null, eps(4))) }
        wait("seen") { vod.newEpisodes.value.isEmpty() }
        // From Home or a notification the Movies tab may have been the last one open: the page's buttons know the title all the same.
        s.onActivity { vod.setKind(Kind.MOVIE); vod.toggleFavourite(series) }; wait("the other tab") { vod.watchlist.value.isEmpty() }
        see(str(R.string.vod_btn_favourited)); s.onActivity { vod.toggleFavourite(series) }; see(str(R.string.vod_btn_favourite))
        click(str(R.string.watchlist_in)); see(str(R.string.watchlist_add)); wait("gone") { vod.savedKeys.value.isEmpty() && runBlocking { dao.of(0) }.isEmpty() }
    }
    @Test fun watchlistOnATv() { launch(DeviceMode.TV); watchlist() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun watchlistOnAPhone() { launch(DeviceMode.PHONE); watchlist() }

    @Test fun aNewEpisodeSaysSo() {
        launch(DeviceMode.TV)
        s.onActivity { app.container.newEpisodes.fresh.value = listOf(org.imdtv.iptvtv.data.series.NewEpisode(show().id, "The Show", 2, 5, 1)) }
        see(str(R.string.newep_one, 2, 5)); pass(7_500); wait("gone again") { app.container.newEpisodes.fresh.value.isEmpty() }
    }

    private fun fail(e: Throwable = java.io.IOException("404")) { repeat(4) { s.onActivity { vm.player.streamError(androidx.media3.common.PlaybackException("no", e, androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)) } }; pass(50) }

    @Test fun aDeadChannelsCopyPlaysInItsPlace() {
        launch(DeviceMode.TV)
        val p = provider()
        fun ch(n: String, url: String) = ChannelEntity(providerId = p, categoryId = runBlocking { app.container.db.categoryDao().byRemoteIds(p, Kind.LIVE).first().id }, remoteId = n, name = n, logo = null, number = null, tvgId = null, streamUrl = url)
        runBlocking { app.container.db.channelDao().upsert(listOf(ch("UK: Ghost One HD", "http://h/a"), ch("Ghost One SD", "http://h/b"), ch("Ghost Two HD", "http://h/c"))) }
        val main = runBlocking { app.container.db.channelDao().shownForGuide(p).single { it.name == "UK: Ghost One HD" } }
        val errors = ArrayList<Any?>()
        val scope = kotlinx.coroutines.MainScope(); with(kotlinx.coroutines.flow.FlowCollector<Any?> { errors += it }) { val to = this; scope.async { vm.player.errors.collect(to) } }
        fun plays(url: String) = wait(url) { vm.player.playingUrl.value == url }
        s.onActivity { live.startOn(main); vm.playFullScreen(main.name, live = true) }; plays("http://h/a")
        fail(); plays("http://h/b"); assertEquals("still the channel picked", main.id, live.previewingId.value)
        fail(); plays("http://h/a"); errors.clear() // the copy is no better: back to the channel
        fail(); wait("its error") { errors.any { it != null } }; assertEquals("http://h/a", vm.player.playingUrl.value)
        s.onActivity { live.preview(main) }; fail(); plays("http://h/b") // picked anew: tried again
        runBlocking { app.container.settings.update { it.copy(backupChannel = false) } }; wait("off") { !live.settings.value.backupChannel }
        s.onActivity { live.preview(main) }; plays("http://h/a"); errors.clear(); fail(); wait("the error at once") { errors.any { it != null } }
        assertEquals("http://h/a", vm.player.playingUrl.value); scope.cancel()
    }

    /** The same match on channels 3 and 4, worded differently; nothing of the kind on 2. */
    private fun games() = runBlocking {
        val db = app.container.db; val now = System.currentTimeMillis()
        val src = db.epgDao().linksFor(db.channelDao().shownForGuide(provider()).map { it.id }).first().sourceId
        fun prog(n: Int, title: String) = ProgrammeEntity(sourceId = src, epgChannelKey = ProgrammeEntity.key(src, "c$n"), start = now - 20 * min, stop = now + 15 * min, title = title, desc = null, episodeNum = null, icon = null)
        db.programmeDao().insertAll(listOf(prog(3, "Football: Leeds v Hull"), prog(4, "Championship - Hull City vs Leeds United")))
    }
    @Test fun thisGameOnATv() {
        launch(DeviceMode.TV); games(); play(2); pass(500)
        assertNull("no match on 2", live.thisGame.value)
        s.onActivity { vm.back() }; play(3)
        press(KeyEvent.KEYCODE_DPAD_CENTER); wait("the game is known") { live.thisGame.value != null }
        var on: List<String>? = null
        val scope = kotlinx.coroutines.MainScope(); scope.async { on = live.sameGame(live.previewing!!).map { it.ch.name } }
        wait("the lookup") { on != null }; scope.cancel(); assertEquals(listOf("Channel 4"), on)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun thisGameOnAPhone() {
        launch(DeviceMode.PHONE); games(); play(3)
        click(str(R.string.game_title)); see("Leeds v Hull"); see("Hull City vs Leeds"); rule.onNode(hasClickAction() and hasText("Channel 4")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        wait("the other channel") { vm.player.playingUrl.value == "http://h/4" }
    }

    @Test fun asksWhetherAnyoneIsStillWatching() {
        launch(DeviceMode.TV)
        val series = runBlocking { app.container.db.seriesDao().run { byIds(searchable(app.container.providerRepository.activeProviderId.first()!!).map { it.id }) }.single().item() }
        val eps = (1..9).map { Episode("e$it", 1, it, "Part $it", null, null, null, "http://h/e$it") }
        s.onActivity { vod.details.value = mapOf(series.detailKey to VodDetail(null, null, null, null, null, null, eps)); vod.play("http://h/e1", series, "e1"); vm.playFullScreen("The Show", live = false) }
        fun on(n: Int) = wait("episode $n") { vm.player.playingUrl.value == "http://h/e$n" }
        @Suppress("UNCHECKED_CAST") val ended = vm.player.javaClass.getDeclaredField("_ended").apply { isAccessible = true }.get(vm.player) as MutableSharedFlow<String>
        fun end(n: Int) { s.onActivity { ended.tryEmit("http://h/e$n") }; pass(50) }
        runBlocking { app.container.settings.update { it.copy(autoplayNext = true) } }; wait("auto-play") { vod.autoplayNext.value }
        on(1); wait("listening") { ended.subscriptionCount.value > 0 }; end(1); on(2); end(2); on(3)
        press(KeyEvent.KEYCODE_VOLUME_UP) // somebody is there: the count starts again
        end(3); on(4); end(4); on(5); end(5)
        see(str(R.string.still_question)); assertEquals("http://h/e5", vm.player.playingUrl.value)
        click(str(R.string.still_yes)); on(6); wait("answered") { !shown(str(R.string.still_question)) }
        end(6); on(7); end(7); on(8); end(8); see(str(R.string.still_question))
        click(str(R.string.still_no)); wait("stopped") { vm.stack.value.last() !is Screen.Player && vm.player.playingUrl.value == null }
        assertNull(vod.stillWatching.value)
    }

    /** A device with a "speak now" screen shows the microphone; what was said is searched for. One without shows none. */
    private fun voice(mode: DeviceMode) {
        launch(mode); s.onActivity { vm.openSearch() }; wait("search") { vm.stack.value.last() == Screen.Search }; pass(100)
        assertTrue(rule.onAllNodes(hasContentDescription(str(R.string.voice_search))).fetchSemanticsNodes().isEmpty()); s.onActivity { vm.back() }; pass(100)
        val speaks = android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.example.speech"; name = "Speak"; applicationInfo = android.content.pm.ApplicationInfo() } }
        @Suppress("DEPRECATION") org.robolectric.Shadows.shadowOf(app.packageManager).addResolveInfoForIntent(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH), speaks)
        s.onActivity { vm.openSearch() }
        wait("the microphone") { rule.onAllNodes(hasContentDescription(str(R.string.voice_search))).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription(str(R.string.voice_search)) and hasClickAction() or (hasClickAction() and hasAnyDescendant(hasContentDescription(str(R.string.voice_search))))).performClick(); pass(50)
        s.onActivity { a ->
            val shadow = org.robolectric.Shadows.shadowOf(a); val asked = shadow.nextStartedActivityForResult
            assertEquals(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH, asked.intent.action)
            shadow.receiveResult(asked.intent, android.app.Activity.RESULT_OK, android.content.Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS, arrayListOf("Channel 3.")))
        }
        val search = org.imdtv.iptvtv.ui.search.SearchViewModel::class.java; var query = ""
        s.onActivity { query = ViewModelProvider(it)[search].query.value }; assertEquals("Channel 3", query)
        wait("the channel found") { rule.onAllNodes(hasText("Channel 3") and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun voiceSearchOnATv() = voice(DeviceMode.TV)
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun voiceSearchOnAPhone() = voice(DeviceMode.PHONE)

    private fun touch(text: String) { see(text); rule.onAllNodes(hasClickAction() and (hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true)))).onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(100) }
    private fun film() = runBlocking { val c = app.container; val p = provider()
        c.db.movieDao().upsert(listOf(MovieEntity(providerId = p, categoryId = null, remoteId = "m", name = "The Film", poster = null, year = 2001, rating = null, streamUrl = "http://h/m.mp4")))
        c.db.movieDao().byIds(listOf(c.db.movieDao().remoteIds(p).single().id)).single().item() }
    private fun episodes(n: Int) = (1..n).map { Episode("e$it", 1, it, "Part $it", null, null, null, "http://h/e$it") }
    private fun openShow(n: Int = 5) = show().also { series -> s.onActivity { vod.setKind(Kind.SERIES); vod.details.value = mapOf(series.detailKey to VodDetail(null, null, null, null, null, null, episodes(n))); vm.open(series) }; pass(100) }

    /** A new list from a film's page, seen on Home's data and in the tab, renamed and deleted. */
    private fun lists() {
        val m = film(); val dao = app.container.db.titleListDao()
        s.onActivity { vod.setKind(Kind.MOVIE); vm.open(m) }
        touch(str(R.string.lists_add)); rule.mainClock.autoAdvance = false; touch(str(R.string.lists_new)); wait("the box") { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("For the weekend"); pass(50); touch(str(R.string.live_save)); rule.mainClock.autoAdvance = true // the box's blinking cursor is never idle
        wait("made") { vod.lists.value.singleOrNull()?.let { it.name == "For the weekend" && it.items.map { i -> i.id } == listOf(m.id) } == true }
        val l = vod.lists.value.single()
        wait("its own row") { vod.categories.value.any { it.category.id == VodViewModel.LIST_BASE - l.id && it.category.name == "For the weekend" } }
        assertEquals(listOf(m.id), runBlocking { vod.inCategory(VodViewModel.LIST_BASE - l.id) }.map { it.id })
        touch(str(R.string.lists_add)); see("✓  For the weekend"); touch("✓  For the weekend"); wait("out of it") { vod.lists.value.single().items.isEmpty() }
        touch("For the weekend"); wait("in again") { vod.lists.value.single().items.size == 1 }
        touch(str(R.string.lists_manage)); touch("For the weekend"); touch(str(R.string.lists_delete)); see(str(R.string.lists_delete_q, "For the weekend")); assertEquals(1, vod.lists.value.size)
        touch(str(R.string.lists_delete)); wait("gone") { vod.lists.value.isEmpty() && runBlocking { dao.of(0) }.isEmpty() }
    }
    @Test fun listsOnATv() { launch(DeviceMode.TV); lists() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun listsOnAPhone() { launch(DeviceMode.PHONE); lists() }

    /** Every episode once in a random order, then round again; Play afterwards goes in order. */
    private fun shuffleAll() {
        val series = openShow(); val seen = ArrayList<String>()
        touch(str(R.string.shuffle_btn)); wait("one of them") { vm.player.playingUrl.value?.startsWith("http://h/e") == true }
        seen += vm.player.playingUrl.value!!
        repeat(4) { s.onActivity { vod.playNext(vm.player.playingUrl.value!!, pressed = true) }; wait("another") { vm.player.playingUrl.value != seen.last() }; seen += vm.player.playingUrl.value!! }
        assertEquals("all five before one comes again: $seen", 5, seen.toSet().size)
        s.onActivity { vod.playNext(vm.player.playingUrl.value!!, pressed = true) }; wait("round again") { vm.player.playingUrl.value != seen.last() }
        s.onActivity { vod.play("http://h/e2", series, "e2") }; wait("chosen") { vm.player.playingUrl.value == "http://h/e2" }
        wait("in order") { vod.nextAfter("http://h/e2")?.remoteId == "e3" }
    }
    @Test fun shuffleOnATv() { launch(DeviceMode.TV); shuffleAll() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun shuffleOnAPhone() { launch(DeviceMode.PHONE); shuffleAll() }

    /** An episode asked for, then finished: it plays from the file, the page knows it, and its list deletes it. */
    private fun downloads() {
        val series = openShow(); val dao = app.container.db.downloadDao()
        touch(str(R.string.dl_add)); touch(str(R.string.dl_season, 1)); wait("asked for") { vod.downloads.value.size == 5 }
        val row = vod.downloads.value.first { it.episode == "e2" }; val file = java.io.File(app.filesDir, "e2.mp4").apply { writeText("film") }
        vod.downloads.value.filter { it.episode != "e2" }.forEach { runBlocking { dao.delete(it.id) } }
        runBlocking { dao.setLocation(row.id, file.path); dao.setBytes(row.id, 4, 4); dao.setStatus(row.id, org.imdtv.iptvtv.data.downloads.DownloadStatus.DONE) }
        wait("done") { vod.downloads.value.singleOrNull()?.status == org.imdtv.iptvtv.data.downloads.DownloadStatus.DONE }
        s.onActivity { vod.play("http://h/e2", series, "e2") }; wait("the file") { vm.player.playingUrl.value == file.path }
        assertEquals("e3", vod.nextAfter(file.path)?.remoteId); s.onActivity { vm.player.stop() }
        wait("its row") { vod.categories.value.any { it.category.id == VodViewModel.DOWNLOADS_ID } }
        s.onActivity { vm.openDownloads() }; see(str(R.string.dl_wifi)); see(str(R.string.vod_episode_title, "The Show", 1, 2))
        // The internet is gone, and with it the list of episodes: the saved one is still there.
        s.onActivity { vod.details.value = emptyMap(); vod.loadDetail(series) }; wait("offline") { vod.details.value[series.detailKey]?.offline == true }
        assertEquals(listOf("e2"), vod.details.value[series.detailKey]!!.episodes!!.map { it.remoteId })
        touch(str(R.string.vod_episode_title, "The Show", 1, 2)); wait("playing") { vm.player.playingUrl.value == file.path && vm.stack.value.last() is Screen.Player }
        s.onActivity { vod.deleteDownload(row.id) }; wait("gone") { !file.exists() && vod.downloads.value.isEmpty() }
    }
    @Test fun downloadsOnATv() { launch(DeviceMode.TV); downloads() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun downloadsOnAPhone() { launch(DeviceMode.PHONE); downloads() }

    /** The trailer goes to YouTube; a name in the cast opens their page, with what else is in the playlist. */
    private fun cast(phone: Boolean) {
        val m = film(); val al = org.imdtv.iptvtv.data.addons.CastMember(7, "Al Pacino", "Vincent", null)
        s.onActivity { vod.extras.value = mapOf(m.detailKey to org.imdtv.iptvtv.data.addons.TitleExtras("dQw4w9WgXcQ", listOf(al)))
            vod.actorPages[7] = org.imdtv.iptvtv.ui.vod.ActorPage(org.imdtv.iptvtv.data.addons.Person(7, "Al Pacino", null, "An actor.", "1940-04-25", null, null, emptyList(), emptyList()), listOf(m), emptyList())
            vod.setKind(Kind.MOVIE); vm.open(m) }
        touch(str(R.string.trailer_btn)); assertEquals("vnd.youtube:dQw4w9WgXcQ", org.robolectric.Shadows.shadowOf(app).nextStartedActivity.dataString)
        if (!phone) touch(str(R.string.cast_btn))
        touch("Al Pacino"); wait("their page") { vm.stack.value.last() == Screen.Actor(7, "Al Pacino") }; see("An actor."); see(str(R.string.actor_films)); see("The Film")
        touch("The Film"); wait("a title of theirs") { vm.stack.value.last() is Screen.Detail && vm.stack.value.size >= 3 }
        back(); wait("back") { vm.stack.value.last() is Screen.Actor }
    }
    @Test fun trailerAndCastOnATv() { launch(DeviceMode.TV); cast(false) }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun trailerAndCastOnAPhone() { launch(DeviceMode.PHONE); cast(true) }

    /** In a child's profile: no trailer, and the settings and the way out ask for the parental PIN. */
    @Test fun aKidsProfileIsLocked() {
        launch(DeviceMode.TV); val c = app.container
        runBlocking { c.settings.update { it.copy(parentalOn = true, parentalPin = org.imdtv.iptvtv.data.parental.Pin.hash("1234")) }; c.profiles.ensureMain("Main"); c.profiles.add("Kim", 1)
            val kim = c.db.profileDao().all().last().id; assertTrue(c.profiles.setKids(kim, true)); c.profiles.switchTo(kim) }
        wait("a child is here") { vod.kidsInUse.value && vm.profiles.value.any { it.active && it.kids } }
        val m = film(); s.onActivity { vod.setKind(Kind.MOVIE); vm.open(m) }; see(str(R.string.lists_add)); assertFalse(shown(str(R.string.trailer_btn)))
        s.onActivity { vm.openSettings(org.imdtv.iptvtv.ui.settings.SettingsGroup.entries.first()) }; wait("the PIN") { c.parental.request.value != null }; assertFalse(vm.stack.value.any { it is Screen.Settings })
        s.onActivity { c.parental.request.value?.complete(false) }; pass(100); assertFalse(vm.stack.value.any { it is Screen.Settings })
        val main = vm.profiles.value.first { it.name == "Main" }
        s.onActivity { vm.chooseProfile(main) }; wait("the PIN again") { c.parental.request.value != null }; assertTrue(runBlocking { c.profiles.kidsInUse() })
        s.onActivity { c.parental.request.value?.complete(true) }; wait("out") { runBlocking { !c.profiles.kidsInUse() } }
    }
}
