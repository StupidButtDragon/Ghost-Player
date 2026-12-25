package org.imdtv.iptvtv.player

import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream

/** Subtitles shown [delayMs] later (- = earlier) than the file says: the subtitle renderer is told a shifted time. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class SubtitleShift(private val real: Renderer, private val delayMs: () -> Int) : Renderer by real {
    private fun at(positionUs: Long) = positionUs - delayMs() * 1000L
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) = real.render(at(positionUs), elapsedRealtimeUs)
    override fun resetPosition(positionUs: Long) = real.resetPosition(at(positionUs))
    override fun enable(configuration: RendererConfiguration, formats: Array<Format>, stream: SampleStream, positionUs: Long, joining: Boolean,
                        mayRenderStartOfStream: Boolean, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) =
        real.enable(configuration, formats, stream, at(positionUs), joining, mayRenderStartOfStream, startPositionUs, offsetUs, mediaPeriodId)
    /** The player tells only Media3's own class where the film ends, so a longer subtitle file would keep it from ending: never waited for. */
    override fun isEnded() = real.isEnded || real.isCurrentStreamFinal
    // Java's default methods aren't passed on by `by`.
    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long) = real.getDurationToProgressUs(at(positionUs), elapsedRealtimeUs)
    override fun setPlaybackSpeed(currentPlaybackSpeed: Float, targetPlaybackSpeed: Float) = real.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed)
    override fun enableMayRenderStartOfStream() = real.enableMayRenderStartOfStream()
    override fun release() = real.release()
}
