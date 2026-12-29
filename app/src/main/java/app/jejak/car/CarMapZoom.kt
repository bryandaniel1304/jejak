package app.jejak.car

/**
 * Zoom rules for the Android Auto map. The map draws whole OSM tile levels, so zoom is an
 * integer level; the user's choice is kept as an offset from the default level, which differs
 * between free driving and turn-by-turn guidance.
 */
object CarMapZoom {
    /** Whole city / region. */
    const val MIN_ZOOM = 10

    /** Highest level tile.openstreetmap.org serves. */
    const val MAX_ZOOM = 19

    const val DEFAULT_ZOOM = 16
    const val NAVIGATION_ZOOM = 17

    /** A pinch must grow or shrink the map by this factor before the level changes. */
    const val PINCH_STEP = 1.6f

    fun baseZoom(navigating: Boolean): Int = if (navigating) NAVIGATION_ZOOM else DEFAULT_ZOOM

    fun effective(navigating: Boolean, offset: Int): Int =
        (baseZoom(navigating) + offset).coerceIn(MIN_ZOOM, MAX_ZOOM)

    /**
     * New offset after the user zooms by [delta] levels. The result is clamped so the level the
     * user sees stays inside MIN_ZOOM..MAX_ZOOM and repeated presses at a limit are no-ops.
     */
    fun step(navigating: Boolean, offset: Int, delta: Int): Int {
        val target = (effective(navigating, offset) + delta).coerceIn(MIN_ZOOM, MAX_ZOOM)
        return target - baseZoom(navigating)
    }

    fun canZoomIn(navigating: Boolean, offset: Int): Boolean = effective(navigating, offset) < MAX_ZOOM

    fun canZoomOut(navigating: Boolean, offset: Int): Boolean = effective(navigating, offset) > MIN_ZOOM

    /** Accumulated pinch scale and the whole levels it adds up to so far. */
    data class Pinch(val pendingScale: Float, val levels: Int)

    /**
     * Folds one pinch event (Android Auto sends a stream of small factors, and 2.0 for a
     * double tap) into [pendingScale]. Every time the running scale passes PINCH_STEP in either
     * direction one zoom level is taken out of it.
     */
    fun pinch(pendingScale: Float, scaleFactor: Float): Pinch {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return Pinch(pendingScale, 0)
        var scale = pendingScale * scaleFactor
        var levels = 0
        while (scale >= PINCH_STEP) {
            scale /= PINCH_STEP
            levels++
        }
        while (scale <= 1f / PINCH_STEP) {
            scale *= PINCH_STEP
            levels--
        }
        return Pinch(scale, levels)
    }
}
