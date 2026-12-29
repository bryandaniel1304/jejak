package app.jejak

import app.jejak.car.CarMapZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMapZoomTest {

    @Test
    fun defaultLevelsMatchThePreviousFixedZoom() {
        assertEquals(16, CarMapZoom.effective(navigating = false, offset = 0))
        assertEquals(17, CarMapZoom.effective(navigating = true, offset = 0))
    }

    @Test
    fun buttonsStepOneLevelAndStopAtTheLimits() {
        var offset = 0
        repeat(20) { offset = CarMapZoom.step(navigating = false, offset = offset, delta = +1) }
        assertEquals(CarMapZoom.MAX_ZOOM, CarMapZoom.effective(false, offset))
        assertFalse(CarMapZoom.canZoomIn(false, offset))
        assertTrue(CarMapZoom.canZoomOut(false, offset))

        repeat(40) { offset = CarMapZoom.step(navigating = false, offset = offset, delta = -1) }
        assertEquals(CarMapZoom.MIN_ZOOM, CarMapZoom.effective(false, offset))
        assertFalse(CarMapZoom.canZoomOut(false, offset))
        // One press back in moves exactly one level, no matter how often "out" was pressed at the limit.
        offset = CarMapZoom.step(false, offset, +1)
        assertEquals(CarMapZoom.MIN_ZOOM + 1, CarMapZoom.effective(false, offset))
    }

    @Test
    fun userZoomCarriesIntoNavigationWithinLimits() {
        val offset = CarMapZoom.step(navigating = false, offset = 0, delta = -3) // level 13 while driving freely
        assertEquals(14, CarMapZoom.effective(navigating = true, offset = offset))
        val deep = CarMapZoom.step(navigating = false, offset = 0, delta = +3) // level 19
        assertEquals(CarMapZoom.MAX_ZOOM, CarMapZoom.effective(navigating = true, offset = deep))
    }

    @Test
    fun doubleTapZoomsInOneLevel() {
        val r = CarMapZoom.pinch(1f, 2f)
        assertEquals(1, r.levels)
    }

    @Test
    fun smallPinchStepsAccumulateBeforeChangingLevel() {
        var pending = 1f
        var levels = 0
        repeat(4) {
            val r = CarMapZoom.pinch(pending, 1.1f) // 1.1^4 = 1.46 < 1.6
            pending = r.pendingScale
            levels += r.levels
        }
        assertEquals(0, levels)
        val r = CarMapZoom.pinch(pending, 1.1f) // 1.61 >= 1.6
        assertEquals(1, r.levels + levels)
    }

    @Test
    fun pinchingOutZoomsOutAndBadFactorsAreIgnored() {
        assertEquals(-1, CarMapZoom.pinch(1f, 0.5f).levels)
        assertEquals(-2, CarMapZoom.pinch(1f, 0.3f).levels)
        assertEquals(0, CarMapZoom.pinch(1f, 0f).levels)
        assertEquals(0, CarMapZoom.pinch(1f, Float.NaN).levels)
        assertEquals(1f, CarMapZoom.pinch(1f, -2f).pendingScale)
    }
}
