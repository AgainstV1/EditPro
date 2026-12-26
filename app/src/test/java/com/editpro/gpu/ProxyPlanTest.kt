package com.editpro.gpu

import org.junit.Assert.assertEquals
import org.junit.Test

class ProxyPlanTest {
    @Test fun startsAtThePlayhead() = assertEquals(3, ProxyPlan.next(8, 3, emptySet()))

    @Test fun thenNextThenPrevious() {
        assertEquals(4, ProxyPlan.next(8, 3, setOf(3)))
        assertEquals(2, ProxyPlan.next(8, 3, setOf(3, 4)))
    }

    @Test fun nothingLeft() = assertEquals(null, ProxyPlan.next(2, 0, setOf(0, 1)))

    @Test fun shortLastPieceCounts() = assertEquals(2, ProxyPlan.count(10_000_001L))
}
