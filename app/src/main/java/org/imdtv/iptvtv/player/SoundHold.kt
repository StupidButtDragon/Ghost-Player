package org.imdtv.iptvtv.player

import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/** Stops the sound, and with it the clock the picture follows, until [until]: loading and decoding go on, so a decoder that fell behind
 *  catches up. The idea is OwnTV_Core's (DelayedClockAudioSink). All calls come from the playback thread, which asks for the position on every pass. */
@androidx.annotation.OptIn(UnstableApi::class)
internal open class SoundHold(sink: AudioSink, private val until: () -> Long, private val now: () -> Long = SystemClock::elapsedRealtime) : ForwardingAudioSink(sink) {
    private var playing = false
    private var held = false
    override fun play() { playing = true; held = now() < until(); if (!held) super.play() }
    override fun pause() { playing = false; super.pause() }
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val hold = now() < until()
        if (playing && hold != held) { held = hold; if (hold) super.pause() else super.play() }
        return super.getCurrentPositionUs(sourceEnded)
    }
}
