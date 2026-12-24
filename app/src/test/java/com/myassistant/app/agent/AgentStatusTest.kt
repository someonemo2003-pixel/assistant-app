package com.myassistant.app.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentStatusTest {
    @Test fun countsFromTheStart() = assertEquals(12L, AgentStatus.secondsBetween(1_000L, 13_900L))

    @Test fun nothingStartedYetIsZeroNotDecades() = assertEquals(0L, AgentStatus.secondsBetween(0L, 1_797_000_000_000L))

    @Test fun aClockMovedBackIsZeroNotNegative() = assertEquals(0L, AgentStatus.secondsBetween(5_000L, 1_000L))
}
