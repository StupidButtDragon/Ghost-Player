package org.imdtv.iptvtv.player

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class BackgroundSoundTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val h = object : SoundHost {
        override var title = "News"; override var line: String? = "Weather"; override var live = true; override var loaded = true; override var playing = true
        override var position = 0L; override var length = 0L
        var steps = 0; var stopped = 0
        override fun play(on: Boolean) { playing = on }
        override fun step(dir: Int) { steps += dir }
        override fun seek(to: Long) { position = to }
        override fun stop() { stopped++; loaded = false }
    }
    private lateinit var c: org.robolectric.android.controller.ServiceController<PlaybackService>
    private val s get() = shadowOf(c.get())
    private fun start() { assertTrue(BackgroundSound.begin(app, h)); assertNotNull("asked for", shadowOf(app).nextStartedService); c = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 1) }
    private fun press(a: String) { c.withIntent(Intent(a)).startCommand(0, 2) }
    private fun pass(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)
    private fun labels() = s.lastForegroundNotification.actions.map { it.title.toString() }
    @After fun tidy() { BackgroundSound.end() }

    @Test fun buttonsWorkFromOutside() {
        start()
        assertEquals("News", s.lastForegroundNotification.extras.getString("android.title")); assertTrue("Pause" in labels()); assertTrue("Stop" in labels())
        press(PlaybackService.PAUSE); assertFalse(h.playing); assertTrue(labels().toString(), "Play" in labels())
        press(PlaybackService.PLAY); assertTrue(h.playing)
        press(PlaybackService.ON); press(PlaybackService.ON); press(PlaybackService.BACK); assertEquals(1, h.steps)
        h.title = "Film"; h.live = false; h.length = 90_000; pass(1_500); assertEquals("Film", s.lastForegroundNotification.extras.getString("android.title"))
        press(PlaybackService.STOP); assertEquals(1, h.stopped); assertTrue(s.isStoppedBySelf); assertNull(BackgroundSound.host)
    }

    @Test fun backInTheAppItOnlyGoesQuietlyAway() {
        start(); BackgroundSound.end(); assertTrue(s.isStoppedBySelf); assertEquals(0, h.stopped); assertTrue(h.playing); assertNull(BackgroundSound.service)
        // Back before the service had even started: it still shows itself, as Android demands, and goes.
        BackgroundSound.begin(app, h); BackgroundSound.end()
        c = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 1); assertTrue("was shown", s.isForegroundStopped); assertTrue(s.isStoppedBySelf)
    }

    @Test fun aTimerEndsItAndALongPauseLetsTheStreamGo() {
        start(); h.loaded = false; pass(3_000); assertFalse("between two channels", s.isStoppedBySelf); h.loaded = true; pass(8_000); assertFalse(s.isStoppedBySelf)
        h.loaded = false; pass(9_000); assertTrue(s.isStoppedBySelf); assertEquals(0, h.stopped)
        h.loaded = true; h.playing = false; start(); pass(9 * 60_000L); assertFalse(s.isStoppedBySelf); pass(2 * 60_000L); assertTrue(s.isStoppedBySelf); assertEquals(1, h.stopped)
    }

    @Test @Config(sdk = [34]) fun aCallPausesItAndItGoesOnAfter() {
        start(); val l = shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.audioFocusRequest.let { shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.listener }
        l.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); assertFalse(h.playing); l.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN); assertTrue(h.playing)
        l.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS); l.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN); assertFalse("another player took over", h.playing)
    }

    @Test fun swipedAwayItStops() { start(); c.get().onTaskRemoved(null); assertEquals(1, h.stopped); assertTrue(s.isStoppedBySelf) }
}
