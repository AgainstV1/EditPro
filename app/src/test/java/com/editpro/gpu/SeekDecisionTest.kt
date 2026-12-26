package com.editpro.gpu

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekDecisionTest {
    private fun seek(t: Long, anchor: Long, previous: Long) =
        VideoFrameDecoder.shouldSeek(t * 1_000_000, anchor * 1_000_000, previous * 1_000_000)

    @Test
    fun catchingUpFromKeyframeDoesNotSeekAgain() = assertFalse(seek(18, 10, 18))

    @Test
    fun backwardScrubSeeks() = assertTrue(seek(5, 18, 18))

    @Test
    fun bigForwardJumpSeeks() = assertTrue(seek(60, 18, 18))
}
