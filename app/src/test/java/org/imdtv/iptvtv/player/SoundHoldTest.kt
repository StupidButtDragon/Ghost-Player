package org.imdtv.iptvtv.player

import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class SoundHoldTest {
    @Test fun theSoundStandsStillForAMomentThenGoesOn() {
        val calls = ArrayList<String>(); var now = 0L; var until = 0L
        val real = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, m, _ -> if (m.name != "getCurrentPositionUs") calls += m.name; if (m.name == "getCurrentPositionUs") 5L else null } as AudioSink
        val s = SoundHold(real, { until }, { now })
        s.play(); s.getCurrentPositionUs(false); assertEquals(listOf("play"), calls)
        until = 300; s.getCurrentPositionUs(false); s.getCurrentPositionUs(false); assertEquals(listOf("play", "pause"), calls)
        now = 300; s.getCurrentPositionUs(false); s.getCurrentPositionUs(false); assertEquals(listOf("play", "pause", "play"), calls)
        // Paused by the viewer: it doesn't start by itself.
        s.pause(); until = 600; s.getCurrentPositionUs(false); now = 700; s.getCurrentPositionUs(false); assertEquals("pause", calls.last())
    }
}
