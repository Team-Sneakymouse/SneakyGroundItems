package com.danidipp.sneakygrounditems.interaction

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GroundItemReachTest {
    @Test
    fun `reach follows the player's block reach up to the cap`() {
        assertEquals(2.5, cappedReach(2.5))
        assertEquals(5.5, cappedReach(5.5))
        assertEquals(8.0, cappedReach(64.0))
        assertEquals(4.5, cappedReach(null))
    }
}
