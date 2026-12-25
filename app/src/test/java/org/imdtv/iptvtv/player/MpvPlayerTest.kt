package org.imdtv.iptvtv.player

import android.content.Context
import android.os.Looper
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.data.settings.PlayerEngine
import org.imdtv.iptvtv.data.db.insertTestProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class MpvPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Remembers what it was told; the test plays libmpv's side. */
    private class FakeCore : MpvCore {
        val told = CopyOnWriteArrayList<String>()
        lateinit var events: MpvCore.Events
        override fun create(context: Context, options: Map<String, String>, observed: Map<String, Int>, events: MpvCore.Events) { this.events = events; events.property("idle-active", true) }
        override fun set(name: String, value: String) { told += "$name=$value" }
        override fun command(vararg args: String) { told += args.joinToString(" "); if (args[0] == "stop") events.property("idle-active", true) }
        override fun attach(surface: Surface) { told += "attach" }
        override fun detach() { told += "detach" }
        fun loads() = told.filter { it.startsWith("loadfile") }
    }
    private val core = FakeCore()
    private val mpv = MpvPlayer(context, core)
    private val manager = PlayerManager(context).also { it.newMpv = { mpv } }

    @After fun release() { manager.release(); db.close() }

    /** Lets libmpv's thread and the main one finish what they were given. */
    private fun settle(ms: Long = 0) {
        repeat(3) { shadowOf(mpvLooper()).idle(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms / 3)) }
        // What the main thread just gave libmpv's runs on a real thread: without this a slow machine checks too early.
        shadowOf(mpvLooper()).idle(); shadowOf(Looper.getMainLooper()).idle()
    }
    private fun mpvLooper(): Looper = MpvPlayer::class.java.getDeclaredField("thread").apply { isAccessible = true }.let { (it.get(mpv) as android.os.HandlerThread).looper }

    private fun plays(tracks: String = VIDEO, seekable: Boolean = true) {
        settle()
        core.events.event(MPVLib.MPV_EVENT_START_FILE)
        core.events.property("idle-active", false)
        core.events.property("seekable", seekable)
        core.events.property("duration", 3600.0)
        core.events.property("track-list", tracks)
        core.events.event(MPVLib.MPV_EVENT_FILE_LOADED)
        core.events.property("time-pos", 0.0)
        core.events.event(MPVLib.MPV_EVENT_PLAYBACK_RESTART)
        settle(900)
    }
    private fun fails(why: String) {
        settle()
        core.events.event(MPVLib.MPV_EVENT_START_FILE)
        core.events.property("idle-active", false)
        core.events.problem(why)
        core.events.event(MPVLib.MPV_EVENT_END_FILE)
        core.events.property("idle-active", true)
        settle(600)
    }

    @Test fun liveTvUsesExoPlayerAndFilmsLibmpv() {
        manager.play("http://x/1.ts", null)
        assertTrue(manager.player is ExoPlayer)
        manager.play("http://x/film.mkv", "UA", vod = true, startMs = 60_000)
        assertTrue(manager.player === mpv)
        settle()
        assertEquals(listOf("loadfile http://x/film.mkv replace"), core.loads())
        assertTrue("user-agent=UA" in core.told); assertTrue("start=60.000" in core.told)
        manager.play("http://x/2.ts", null)
        settle()
        assertTrue(manager.player is ExoPlayer)
        assertEquals("the film's connection closes", "stop", core.told.last { it == "stop" || it.startsWith("loadfile") })
    }

    @Test fun theSettingDecides() {
        manager.engine = PlayerEngine.EXOPLAYER
        manager.play("http://x/film.mkv", null, vod = true)
        assertTrue(manager.player is ExoPlayer)
        manager.engine = PlayerEngine.MPV
        manager.play("http://x/1.ts", null)
        assertTrue(manager.player === mpv)
        manager.play("smb://x/film.mkv", null, vod = true)
        assertTrue("network shares stay with ExoPlayer", manager.player is ExoPlayer)
        manager.timeshiftMinutes = 30
        manager.play("http://x/2.ts", null)
        assertTrue("live pause is ExoPlayer's", manager.player is ExoPlayer)
    }

    @Test fun withoutTheLibraryEverythingIsExoPlayers() {
        val m = PlayerManager(context).also { it.newMpv = { null }; it.engine = PlayerEngine.MPV }
        m.play("http://x/film.mkv", null, vod = true)
        assertTrue(m.player is ExoPlayer)
        m.streamError(PlaybackException("x", null, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertTrue(m.player is ExoPlayer)
        m.release()
    }

    @Test fun whatExoPlayerCantDecodeLibmpvTriesOnce() {
        manager.play("http://x/1.ts", null)
        manager.streamError(PlaybackException("x", null, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertTrue(manager.player === mpv)
        assertTrue(manager.player.playWhenReady)
        assertEquals("http://x/1.ts", manager.playingUrl.value)
        fails("Failed to recognize file format.")
        assertTrue("no going back and forth", manager.player === mpv)
        manager.stop()
        manager.play("http://x/1.ts", null)
        assertTrue("remembered", manager.player === mpv)
    }

    @Test fun aLostConnectionKeepsTheEngine() {
        manager.play("http://x/1.ts", null)
        manager.streamError(PlaybackException("x", java.net.ConnectException(), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(manager.player is ExoPlayer)
    }

    @Test fun whatLibmpvCantPlayExoPlayerTriesFromTheSamePlace() {
        manager.play("http://x/film.mkv", null, vod = true, startMs = 90_000)
        fails("Failed to recognize file format.")
        assertTrue(manager.player is ExoPlayer)
        assertEquals(90_000, manager.player.currentPosition)
    }

    @Test fun aRefusedFilmIsTriedAgainThenReported() {
        val shown = mutableListOf<PlaybackException?>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { manager.errors.collect { shown += it } }
        manager.play("http://x/film.mkv", null, vod = true)
        repeat(3) { n -> fails("http: HTTP error 404 Not Found"); assertEquals(n + 1, core.loads().size); settle(1000L shl n) }
        assertEquals(4, core.loads().size)
        assertTrue(manager.player === mpv)
        assertTrue(shown.isEmpty())
        fails("http: HTTP error 404 Not Found")
        assertEquals(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, shown.single()?.errorCode)
        job.cancel()
    }

    @Test fun playsPausesSeeksAndEnds() {
        val ended = mutableListOf<String>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { manager.ended.collect { ended += it } }
        manager.play("http://x/film.mkv", null, vod = true)
        assertEquals(Player.STATE_BUFFERING, mpv.playbackState)
        plays()
        assertEquals(Player.STATE_READY, mpv.playbackState); assertTrue(mpv.isPlaying)
        assertEquals(3_600_000, mpv.duration)
        manager.player.playWhenReady = false; settle()
        assertEquals("pause=yes", core.told.last()); assertFalse(mpv.isPlaying)
        manager.player.seekTo(600_000); settle()
        assertEquals("seek 600.000 absolute", core.told.last()); assertEquals(600_000, mpv.currentPosition)
        core.events.property("time-pos", 600.0); core.events.event(MPVLib.MPV_EVENT_PLAYBACK_RESTART); settle(900)
        assertEquals(600_000, mpv.currentPosition)
        core.events.property("time-pos", 3_599.0); core.events.property("eof-reached", true); settle()
        assertEquals(Player.STATE_ENDED, mpv.playbackState)
        assertEquals(listOf("http://x/film.mkv"), ended)
        job.cancel()
    }
    @Test fun aLiveChannelThatEndsIsLoadedAgain() {
        manager.engine = PlayerEngine.MPV
        manager.play("http://x/1.ts", null)
        plays()
        assertEquals("live has no length", C.TIME_UNSET, mpv.duration)
        core.events.property("eof-reached", true); settle()
        assertNotNull(mpv.playerError)
        settle(1_500)
        assertEquals(2, core.loads().size)
        assertNull(mpv.playerError)
    }

    @Test fun aFilmCutOffHalfwayGoesOnFromThere() {
        manager.play("http://x/film.mkv", null, vod = true)
        plays()
        core.events.property("time-pos", 1_000.0); core.events.property("eof-reached", true); settle()
        assertEquals(Player.STATE_IDLE, mpv.playbackState)
        settle(1_500)
        assertEquals(2, core.loads().size); assertTrue("start=1000.000" in core.told)
    }

    /** libmpv only tells of changes: the second film's size and length are the first's. */
    @Test fun aSecondFilmOfTheSameSizeHasItsSizeToo() {
        manager.play("http://x/1.mkv", null, vod = true); settle()
        core.events.event(MPVLib.MPV_EVENT_START_FILE); core.events.property("dwidth", 960L); core.events.property("dheight", 540L); settle()
        assertEquals("only its empty window", 0, mpv.videoSize.height)
        core.events.property("dwidth", 1920L); core.events.property("dheight", 1080L); plays()
        assertEquals(1080, mpv.videoSize.height)
        manager.play("http://x/2.mkv", null, vod = true); settle()
        assertEquals("not yet", 0, mpv.videoSize.height); assertEquals(C.TIME_UNSET, mpv.duration)
        core.events.event(MPVLib.MPV_EVENT_START_FILE); core.events.property("idle-active", false); core.events.event(MPVLib.MPV_EVENT_PLAYBACK_RESTART); settle()
        assertEquals(1080, mpv.videoSize.height); assertEquals(3_600_000, mpv.duration)
        assertEquals(Player.STATE_READY, mpv.playbackState)
    }

    @Test fun tracksAreListedAndPicked() {
        manager.play("http://x/film.mkv", null, vod = true)
        plays("""[{"id":1,"type":"video","codec":"h264","selected":true,"demux-w":1920,"demux-h":1080,"demux-fps":25.0},{"id":1,"type":"audio","lang":"en","codec":"dts","selected":true,"demux-channel-count":6},
            {"id":2,"type":"audio","lang":"fr","title":"VF","selected":false,"demux-channel-count":2},{"id":1,"type":"sub","lang":"en","codec":"subrip","selected":false},{"id":2,"type":"video","albumart":true}]""")
        assertEquals(listOf("English · 5.1", "VF · French · stereo"), manager.trackChoices(C.TRACK_TYPE_AUDIO).map { it.label })
        assertEquals(1080, manager.formats.value.height); assertEquals(6, manager.formats.value.audioChannels)
        manager.trackChoices(C.TRACK_TYPE_AUDIO)[1].pick(); settle()
        assertEquals("aid=2", core.told.last())
        manager.trackChoices(C.TRACK_TYPE_TEXT).single().pick(); settle()
        assertEquals("sid=1", core.told.last())
        manager.player.trackSelectionParameters = manager.player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build(); settle()
        assertEquals("sid=no", core.told.last())
    }

    private val db = org.imdtv.iptvtv.data.db.inMemoryDb()
    private fun remembering() = TrackMemory(db.trackPickDao(), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)).also { manager.memory = it }
    private val series = TrackKey(org.imdtv.iptvtv.data.model.Kind.SERIES, 7, 1)
    private fun off() { manager.player.trackSelectionParameters = manager.player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
    private fun audio(vararg names: Pair<String, String?>, subs: String = "") = names.withIndex().joinToString(",", "[", "$subs]") { (i, n) ->
        """{"id":${i + 1},"type":"audio","lang":"${n.first}",${n.second?.let { "\"title\":\"$it\"," }.orEmpty()}"codec":"aac","selected":${i == 0}}""" }

    @Test fun aSeriesKeepsTheSoundAndSubtitlesPicked() {
        remembering()
        manager.setSubtitles(true, "en")
        val sub = """,{"id":1,"type":"sub","lang":"en","codec":"subrip","selected":true}"""
        manager.play("http://x/1.mkv", null, vod = true, trackKey = series)
        plays(audio("en" to null, "fr" to null, subs = sub))
        manager.trackChoices(C.TRACK_TYPE_AUDIO)[1].pick(); off(); manager.setSubtitleDelay(700); settle()
        // The next episode has them in another order, with one more.
        manager.play("http://x/2.mkv", null, vod = true, trackKey = series)
        plays(audio("de" to null, "en" to null, "fr" to null, subs = sub)); settle()
        assertEquals("aid=3", core.told.last { it.startsWith("aid=") }); assertEquals("sid=no", core.told.last { it.startsWith("sid=") }); assertEquals("sub-delay=0.700", core.told.last { it.startsWith("sub-delay") })
        // Another title starts as the settings say.
        manager.play("http://x/film.mkv", null, vod = true, trackKey = TrackKey(org.imdtv.iptvtv.data.model.Kind.MOVIE, 7, 1))
        plays(audio("en" to null, "fr" to null, subs = sub)); settle()
        assertEquals("aid=auto", core.told.last { it.startsWith("aid=") }); assertEquals("sid=auto", core.told.last { it.startsWith("sid=") }); assertEquals("sub-delay=0.000", core.told.last { it.startsWith("sub-delay") })
        // The screen made anew sets the same setting again: nothing changes. Loading it again (a retry) neither.
        manager.play("http://x/1.mkv", null, vod = true, trackKey = series); plays(audio("en" to null, "fr" to null, subs = sub)); settle()
        manager.setSubtitles(true, "en"); settle()
        assertEquals("sid=no", core.told.last { it.startsWith("sid=") }); assertEquals("aid=2", core.told.last { it.startsWith("aid=") })
        manager.toBackground(); manager.toForeground(); plays(audio("en" to null, "fr" to null, subs = sub)); settle()
        assertEquals("sid=no", core.told.last { it.startsWith("sid=") }); assertEquals("aid=2", core.told.last { it.startsWith("aid=") })
    }

    /** Paused here while another device goes on: its place is the newer one and stays. */
    @Test fun aPausedFilmIsNotSavedAgain() {
        val told = java.util.Collections.synchronizedList(ArrayList<Long>())
        val list = kotlinx.coroutines.runBlocking { db.insertTestProvider() }
        val w = WatchProgress(manager, db.progressDao(), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) { told += it.positionMs }
        manager.play("http://x/film.mkv", null, vod = true); w.start(list, org.imdtv.iptvtv.data.model.Kind.MOVIE, 7, "", "http://x/film.mkv")
        plays(); manager.player.playWhenReady = false; core.events.property("time-pos", 600.0); settle()
        fun saved() = kotlinx.coroutines.runBlocking { w.saved?.join(); told.toList() }
        w.save(); saved(); w.save(); assertEquals(listOf(600_000L), saved())
        core.events.property("time-pos", 700.0); settle(); w.save(); assertEquals(listOf(600_000L, 700_000L), saved())
    }

    @Test fun changingLiveSubtitlesCountsForEveryChannelAgain() {
        val m = remembering(); val ch = TrackKey(org.imdtv.iptvtv.data.model.Kind.LIVE, 3, 1)
        manager.setSubtitles(false, "en", liveOn = true)
        m.change(ch) { it.copy(text = "", audio = "a") }; m.change(series) { it.copy(text = "") }
        manager.setSubtitles(false, "en", liveOn = true); assertEquals("", m.get(ch)?.text)
        manager.setSubtitles(false, "en", liveOn = false)
        assertEquals(null, m.get(ch)?.text); assertEquals("a", m.get(ch)?.audio); assertEquals("", m.get(series)?.text)
    }

    @Test fun tracksAreFoundByName() {
        fun n(l: String?, t: String? = null, ch: Int = 2, i: Int = 0) = TrackName(l, t, ch, i)
        val all = listOf(n("en", null, 6, 0), n("en", "Commentary", 2, 1), n("fr", null, 2, 2))
        assertEquals(all[1], TrackName.find(n("en", "Commentary", 2, 5), all)); assertEquals(all[0], TrackName.find(n("en", null, 2), all))
        assertEquals(all[0], TrackName.find(n("en", "Stereo", 6), all)); assertEquals(null, TrackName.find(n("de"), all))
        assertEquals("no names: by place", n(null, i = 1), TrackName.find(n(null, i = 1), listOf(n(null), n(null, i = 1)))); assertEquals(null, TrackName.find(n(null, i = 1), all))
        assertEquals(all[1], TrackName.decode(all[1].encode())); assertEquals(null, TrackName.decode("rubbish"))
    }

    @Test fun theSubtitlesSettingIsPassedOn() {
        manager.setSubtitles(true, "de")
        manager.play("http://x/film.mkv", null, vod = true); settle()
        assertTrue("slang=de" in core.told); assertTrue("sid=auto" in core.told)
    }

    @Test fun subtitlesFollowTheTvsCaptionSettings() {
        assertEquals(mapOf("sub-scale" to "1.0", "sub-color" to "#FFFFFFFF", "sub-back-color" to "#00000000", "sub-border-style" to "outline-and-shadow"), MpvPlayer.captionStyle(context))
        android.provider.Settings.Secure.putInt(context.contentResolver, "accessibility_captioning_enabled", 1)
        android.provider.Settings.Secure.putFloat(context.contentResolver, "accessibility_captioning_font_scale", 1.5f)
        assertEquals("1.5", MpvPlayer.captionStyle(context)["sub-scale"])
    }

    @Test fun aSubtitleFontIsNamedForEveryAlphabetOnOffer() {
        val roboto = setOf("bg", "cs", "da", "de", "el", "en", "es", "et", "fi", "fr", "hr", "hu", "id", "it", "nl", "no", "pl", "pt", "ro", "ru", "sk", "sv", "tr")
        org.imdtv.iptvtv.data.settings.SUBTITLE_LANGUAGES.forEach { assertEquals(it, it in roboto, MpvPlayer.subtitleFont(it) == null) }
        assertEquals("Noto Sans CJK SC", MpvPlayer.subtitleFont("zh-TW")?.first)
    }

    @Test fun theEngineSurvivesABackup() {
        val s = org.imdtv.iptvtv.data.settings.AppSettings(playerEngine = PlayerEngine.MPV)
        assertEquals(PlayerEngine.MPV, org.imdtv.iptvtv.data.backup.BSettings.of(s).toAppSettings(null).playerEngine)
    }

    @Test fun fourKAndHdrGoStraightToTheTv() {
        assertTrue(straightIsBetter(3840, false, 1920, 3840, false))
        assertFalse("the menus are 4K too", straightIsBetter(3840, false, 3840, 3840, false))
        assertFalse("a 1080p TV", straightIsBetter(3840, false, 1920, 1920, false))
        assertFalse(straightIsBetter(1920, false, 1920, 3840, true))
        assertTrue(straightIsBetter(1920, true, 1920, 1920, true))
        assertFalse("an SDR TV: libmpv turns it to SDR well", straightIsBetter(1920, true, 1920, 1920, false))
        assertFalse("not drawn yet", straightIsBetter(3840, false, 0, 3840, false))
    }

    @Test fun errorsHideLinksAndAreTold() {
        assertEquals("Failed to open <link>", MpvPlayer.hideLinks("Failed to open http://h/movie/user/pass/1.mkv"))
        assertEquals(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, MpvPlayer.mpvError(listOf("tcp: Connection refused"), false).errorCode)
        assertEquals(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, MpvPlayer.mpvError(emptyList(), false).errorCode)
    }

    private companion object { const val VIDEO = """[{"id":1,"type":"video","codec":"h264","selected":true,"demux-w":1920,"demux-h":1080}]""" }
}
