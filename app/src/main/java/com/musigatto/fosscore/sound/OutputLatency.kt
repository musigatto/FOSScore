package com.musigatto.fosscore.sound

import android.media.AudioTrack
import java.lang.reflect.Method

/**
 * The time from the frames a track has played to the ear, in frames: the head of an [AudioTrack]
 * counts the frames the mixer took, but the output holds them a while longer before they sound. A
 * tablet's speakers hold them some tens of milliseconds; a Bluetooth speaker a few hundred (the
 * cursor ran ahead of the sound). Android tells it, with the track's own buffer, through the
 * track's latency; the user's own offset is added on top (a speaker that says less than it holds).
 */
object OutputLatency {
    /**
     * The frames between the track's head and the ear: [trackLatencyMs] (the track's buffer and
     * the output's, null when Android does not tell it) less the buffer's [bufferFrames], plus the
     * user's [offsetMs] (negative: earlier), at [sampleRate]. Never below no latency at all.
     */
    fun frames(trackLatencyMs: Int?, bufferFrames: Int, sampleRate: Int, offsetMs: Int): Long {
        val output = trackLatencyMs?.let { (it.toLong() * sampleRate / 1000 - bufferFrames).coerceAtLeast(0L) } ?: 0L
        return (output + offsetMs.toLong() * sampleRate / 1000).coerceAtLeast(0L)
    }

    // AudioTrack.getLatency(): hidden, but public on every Android the app runs on (ExoPlayer reads
    // it the same way); null when it is not there
    private val getLatency: Method? = runCatching { AudioTrack::class.java.getMethod("getLatency") }.getOrNull()

    /** The latency [track] reports (its buffer and the output's), in ms; null when it reports none. */
    fun trackLatencyMs(track: AudioTrack): Int? = runCatching { getLatency?.invoke(track) as? Int }.getOrNull()
}
