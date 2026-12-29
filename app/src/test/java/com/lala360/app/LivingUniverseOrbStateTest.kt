package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LivingUniverseOrbStateTest {
    @Test
    fun eachStateHasAnExplicitTurkishAccessibilityLabel() {
        assertEquals("Lala hazır", LivingUniverseOrbState.IDLE.accessibilityLabel)
        assertEquals("Lala dinliyor", LivingUniverseOrbState.LISTENING.accessibilityLabel)
        assertEquals("Lala düşünüyor", LivingUniverseOrbState.THINKING.accessibilityLabel)
        assertEquals("Lala hatırlatıyor", LivingUniverseOrbState.REMINDING.accessibilityLabel)
        assertEquals("Lala uyarıyor", LivingUniverseOrbState.WARNING.accessibilityLabel)
    }

    @Test
    fun prototypeExposesExactlyFiveApprovedVisualStates() {
        assertEquals(5, LivingUniverseOrbState.entries.size)
    }
}
