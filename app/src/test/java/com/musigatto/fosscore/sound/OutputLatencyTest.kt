package com.musigatto.fosscore.sound

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The cursor follows the sound heard, not the frames the track played: on a Bluetooth speaker the
 * sound came a fifth of a second after the cursor (the tablet's speakers were in time).
 */
class OutputLatencyTest {
    @Test
    fun aBluetoothSpeakersLatencyIsTheTracksLessItsBuffer() {
        // a track of 3072 frames at 44.1 kHz (70 ms) on an output reporting 250 ms in all
        assertEquals(44_100L * 250 / 1000 - 3072, OutputLatency.frames(250, 3072, 44_100, 0))
    }

    @Test
    fun theUsersOffsetIsAddedAndNothingGoesBelowNoLatency() {
        assertEquals(4410L, OutputLatency.frames(null, 3072, 44_100, 100))
        assertEquals(0L, OutputLatency.frames(50, 3072, 44_100, -200))
    }
}
