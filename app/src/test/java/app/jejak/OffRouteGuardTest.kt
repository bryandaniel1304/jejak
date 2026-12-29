package app.jejak

import app.jejak.data.OffRouteGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffRouteGuardTest {

    @Test
    fun singleStrayFixDoesNotCountAsOffRoute() {
        val g = OffRouteGuard()
        assertFalse(g.update(true, 70.0, 3f, 0L))
        assertFalse(g.update(false, 4.0, 3f, 1_000L))
        assertFalse(g.update(true, 70.0, 3f, 2_000L))
        assertFalse(g.update(false, 4.0, 3f, 3_000L))
    }

    @Test
    fun severalFixesOverAFewSecondsConfirmLeavingTheRoute() {
        val g = OffRouteGuard()
        assertFalse(g.update(true, 60.0, 3f, 0L))
        assertFalse(g.update(true, 65.0, 3f, 1_000L))
        assertFalse(g.update(true, 70.0, 3f, 2_000L)) // three fixes, but only 2 s
        assertTrue(g.update(true, 75.0, 3f, 4_000L))
    }

    @Test
    fun clearlyOnAnotherRoadIsConfirmedQuickly() {
        val g = OffRouteGuard()
        assertFalse(g.update(true, 180.0, 3f, 0L))
        assertTrue(g.update(true, 190.0, 3f, 1_000L))
    }

    @Test
    fun coarseFixesNeitherConfirmNorClear() {
        val g = OffRouteGuard()
        assertFalse(g.update(true, 60.0, 3f, 0L))
        assertFalse(g.update(true, 300.0, 80f, 1_000L))
        assertFalse(g.update(false, 2.0, 80f, 2_000L))
        assertFalse(g.update(true, 62.0, 3f, 3_000L))
        assertTrue(g.update(true, 64.0, 3f, 4_000L))
    }
}
