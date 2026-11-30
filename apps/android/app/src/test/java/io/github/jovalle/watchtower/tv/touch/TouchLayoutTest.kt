package io.github.jovalle.watchtower.tv.touch

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class TouchLayoutTest {
    @Test fun narrowWindowsUseBottomNavigation() {
        assertEquals(TouchNavigation.BottomBar, touchNavigation(520.dp, 900.dp))
        assertEquals(TouchNavigation.BottomBar, touchNavigation(599.dp, 360.dp))
    }

    @Test fun shortWideWindowsUseCompactNavigationRail() {
        assertEquals(TouchNavigation.CompactRail, touchNavigation(600.dp, 360.dp))
        assertEquals(TouchNavigation.CompactRail, touchNavigation(840.dp, 599.dp))
    }

    @Test fun tallerWideWindowsUseNavigationRail() {
        assertEquals(TouchNavigation.Rail, touchNavigation(600.dp, 600.dp))
        assertEquals(TouchNavigation.Rail, touchNavigation(800.dp, 1000.dp))
        assertEquals(TouchNavigation.Rail, touchNavigation(1200.dp, 800.dp))
    }
}
