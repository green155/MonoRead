package com.inkreader.settings

import com.inkreader.settings.TapZones.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class TapZonesTest {
    @Test fun menuInTheCentre() {
        val z = TapZones.CENTER
        assertEquals(Action.MENU, z.action(0.5f, 0.5f, false))
        assertEquals(Action.PREV, z.action(0.1f, 0.5f, false))
        assertEquals(Action.NEXT, z.action(0.9f, 0.5f, false))
        assertEquals(Action.NEXT, z.action(0.5f, 0.9f, false))
        assertEquals(Action.NEXT, z.action(0.5f, 0.1f, false))
    }

    @Test fun menuAlongTheTop() {
        val z = TapZones.TOP
        assertEquals(Action.MENU, z.action(0.1f, 0.05f, false))
        assertEquals(Action.PREV, z.action(0.1f, 0.5f, false))
        assertEquals(Action.NEXT, z.action(0.5f, 0.5f, false))
    }

    @Test fun mirrorSwapsSides() {
        for (z in TapZones.entries) {
            assertEquals(Action.NEXT, z.action(0.1f, 0.8f, true))
            assertEquals(Action.PREV, z.action(0.9f, 0.8f, true))
        }
        assertEquals(Action.MENU, TapZones.CENTER.action(0.5f, 0.5f, true))
    }
}
