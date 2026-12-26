package com.editpro.gpu

import com.editpro.gpu.SeekPlanner.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekPlannerTest {
    private fun us(s: Double) = (s * 1_000_000).toLong()
    private fun plan(t: Double, decoded: Double, previous: Double) =
        SeekPlanner.plan(us(t), us(decoded), us(previous))

    @Test fun firstRequestSeeks() =
        assertEquals(Action.SEEK, SeekPlanner.plan(0L, SeekPlanner.NONE, SeekPlanner.NONE))

    @Test fun frameStillCurrentIsHeld() = assertEquals(Action.HOLD, plan(1.01, 1.02, 1.0))

    @Test fun normalPlaybackDecodes() = assertEquals(Action.DECODE, plan(1.05, 1.0, 1.02))

    @Test fun clockJitterDoesNotSeek() = assertEquals(Action.HOLD, plan(1.005, 1.025, 1.012))

    @Test fun pausedFrameStepBackSeeks() = assertEquals(Action.SEEK, plan(0.967, 1.0, 1.0))

    @Test fun backwardScrubSeeks() = assertEquals(Action.SEEK, plan(5.0, 18.0, 18.0))

    @Test fun catchingUpDoesNotRestart() = assertEquals(Action.DECODE, plan(18.1, 10.0, 18.0))

    @Test fun smallBackwardStepWhileStillBehindDecodes() =
        assertEquals(Action.DECODE, plan(17.0, 10.0, 18.0))

    @Test fun bigForwardJumpSeeks() = assertEquals(Action.SEEK, plan(60.0, 18.0, 18.0))
}
