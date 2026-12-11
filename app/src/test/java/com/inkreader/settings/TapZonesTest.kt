package com.inkreader.settings

import com.inkreader.settings.TapZones.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapZonesTest {
    @Test fun defaults() {
        val z = TapZones.DEFAULT
        assertEquals(Action.PREV, TapZones.action(z, 0, 1, false))
        assertEquals(Action.NEXT, TapZones.action(z, 2, 1, false))
        assertEquals(Action.MENU, TapZones.action(z, 1, 1, false))
        assertEquals(Action.MENU, TapZones.action(z, 1, 0, false))
        assertEquals(Action.NEXT, TapZones.action(z, 1, 2, false))
    }

    @Test fun mirrorSwapsSides() {
        assertEquals(Action.NEXT, TapZones.action(TapZones.DEFAULT, 0, 1, true))
        assertEquals(Action.PREV, TapZones.action(TapZones.DEFAULT, 2, 1, true))
    }

    @Test fun cycleAndValidate() {
        val z = TapZones.cycle(TapZones.DEFAULT, 4)   // centre: menu -> prev
        assertEquals(Action.PREV, TapZones.action(z, 1, 1, false))
        assertTrue(TapZones.valid(z))
        assertFalse(TapZones.valid("PMN"))
        assertFalse(TapZones.valid("XXXXXXXXX"))
        assertEquals(Action.NEXT, TapZones.action("bad", 2, 1, false))   // falls back to the default
    }
}
