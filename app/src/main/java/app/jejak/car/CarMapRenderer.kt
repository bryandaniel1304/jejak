package app.jejak.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Surface
import androidx.car.app.SurfaceContainer
import app.jejak.data.ActiveTrip
import app.jejak.data.LocationFix
import app.jejak.data.LatLon
import app.jejak.data.NavigationEngine
import app.jejak.data.NavigationUiState
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatSpeed
import app.jejak.data.formatTime
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Draws Jejak's map on the Android Auto surface: real OSM tiles around the
 * device's real position, the active OSRM route (remaining + travelled parts),
 * destination, and the next-turn guidance banner. All values come from the
 * shared NavigationController / LocationController; nothing is simulated.
 */
class CarMapRenderer(context: Context) {

    private val tiles = CarTileCache(context)

    @Volatile private var surface: Surface? = null
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var dpi = 160

    /** Debug builds log a frame summary every few seconds (tag JejakCar) to diagnose a frozen car map. */
    private val debugLog = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private var framesSinceLog = 0

    fun debug(message: String) {
        if (debugLog) android.util.Log.d("JejakCar", "${System.identityHashCode(this)} $message")
    }

    @Volatile private var nav: NavigationUiState? = null
    @Volatile private var fix: LocationFix? = null
    @Volatile private var active: ActiveTrip? = null

    /** User zoom, as an offset from CarMapZoom's default level (set from the car's main thread). */
    @Volatile var zoomOffset: Int = 0
        private set
    private var pendingPinch = 1f

    /** False when Jejak lacks "allow all the time" location, so fixes stop while the phone screen is off. */
    @Volatile private var backgroundLocationAllowed = true

    private var thread: Thread? = null
    @Volatile private var running = false

    /**
     * Held for a whole frame (lock canvas, draw, post) and while the surface is taken away.
     * The host frees the surface once onSurfaceDestroyed returns; a frame still drawing into it
     * then aborts the whole process natively ("getFrame() called on a context with no surface!"),
     * which try/catch cannot stop and which also kills auto-tracking.
     */
    private val frameLock = Any()

    fun updateNav(state: NavigationUiState?) {
        nav = state
    }

    fun updateFix(value: LocationFix?) {
        fix = value
    }

    fun updateActive(value: ActiveTrip?) {
        active = value
    }

    fun updateBackgroundLocationAllowed(allowed: Boolean) {
        backgroundLocationAllowed = allowed
    }

    private fun navigating(): Boolean = nav != null

    /** Zoom buttons: +1 / -1 level. */
    fun zoomBy(delta: Int) {
        zoomOffset = CarMapZoom.step(navigating(), zoomOffset, delta)
    }

    /** Pinch and double tap from SurfaceCallback.onScale. */
    fun pinch(scaleFactor: Float) {
        val result = CarMapZoom.pinch(pendingPinch, scaleFactor)
        pendingPinch = result.pendingScale
        if (result.levels != 0) zoomBy(result.levels)
    }

    fun canZoomIn(): Boolean = CarMapZoom.canZoomIn(navigating(), zoomOffset)

    fun canZoomOut(): Boolean = CarMapZoom.canZoomOut(navigating(), zoomOffset)

    fun attach(container: SurfaceContainer) {
        val s = container.surface ?: return
        if (running && surface === s) {
            // Same surface handed over again: keep drawing, only the size may have changed.
            synchronized(frameLock) {
                width = container.width
                height = container.height
                dpi = if (container.dpi > 0) container.dpi else 160
            }
            return
        }
        // A new surface may wrap the same buffer queue as the old one, which stays connected
        // to us (and every lockCanvas on the new one fails) until the old one is released.
        val old = stopLoop()
        if (old != null && old !== s) runCatching { old.release() }
        synchronized(frameLock) {
            surface = s
            width = container.width
            height = container.height
            dpi = if (container.dpi > 0) container.dpi else 160
        }
        startLoop(s)
    }

    fun detach() {
        // Returns only after any in-flight frame has been posted, so the surface is never freed mid-frame.
        val old = stopLoop()
        old?.let { runCatching { it.release() } }
    }

    private fun stopLoop(): Surface? {
        val old: Surface?
        synchronized(frameLock) {
            old = surface
            surface = null
            running = false
        }
        thread?.interrupt()
        thread = null
        return old
    }

    private fun startLoop(s: Surface) {
        running = true
        val t = Thread {
            while (true) {
                synchronized(frameLock) {
                    if (!running || surface !== s) return@Thread
                    val w = width
                    val h = height
                    if (!(w > 0 && h > 0 && s.isValid) && debugLog && ++framesSinceLog >= 23) {
                        framesSinceLog = 0
                        debug("skip frame ${w}x$h valid=${s.isValid}")
                    }
                    if (w > 0 && h > 0 && s.isValid) {
                        var canvas: Canvas? = null
                        try {
                            // Software canvas only, like the Car App Library samples: a hardware canvas
                            // hands the frame to HWUI's RenderThread, which keeps drawing after
                            // unlockCanvasAndPost returns and aborts the process natively if the host
                            // has taken the surface away by then. A software frame finishes here, and a
                            // dead surface only throws a catchable exception.
                            canvas = s.lockCanvas(null)
                            draw(canvas, w, h)
                        } catch (e: Throwable) {
                            // Surface went away mid-frame; next attach restarts cleanly.
                            if (debugLog && ++framesSinceLog >= 23) {
                                framesSinceLog = 0
                                debug("frame failed: $e")
                            }
                        } finally {
                            if (canvas != null) runCatching { s.unlockCanvasAndPost(canvas) }
                        }
                    }
                }
                try {
                    Thread.sleep(220L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        t.name = "JejakCarRender"
        t.isDaemon = true
        thread = t
        t.start()
    }

    // ------------------------------------------------------------------ drawing

    private fun draw(canvas: Canvas, w: Int, h: Int) {
        val d = (dpi / 160f).coerceIn(0.85f, 2.4f)
        canvas.drawColor(MAP_BG)

        val navNow = nav
        val fixNow = fix
        val activeNow = active
        val now = System.currentTimeMillis()

        val activePoint = activeNow?.lastPoint
        val fixStale = fixNow == null || now - fixNow.timeMs > 20_000L
        // Shown in place of normal hints when location has stopped and the likely cause is known.
        val notice = if (fixStale && !backgroundLocationAllowed) {
            "Lokasi terhenti · izinkan lokasi \"sepanjang waktu\" untuk Jejak di HP"
        } else {
            null
        }
        // On route: draw the car on the road, as Google Maps does.
        val onRoad = navNow?.progress?.takeIf { NavigationEngine.snapsToRoute(it) }?.snapped
        val pos: LatLon? = when {
            onRoad != null -> onRoad
            fixNow != null && now - fixNow.timeMs <= 20_000L -> LatLon(fixNow.lat, fixNow.lon)
            navNow?.progress?.snapped != null -> navNow.progress.snapped
            activePoint != null -> LatLon(activePoint.lat, activePoint.lon)
            fixNow != null -> LatLon(fixNow.lat, fixNow.lon)
            else -> null
        }
        if (debugLog && ++framesSinceLog >= 23) {
            framesSinceLog = 0
            val fixAge = fixNow?.let { (now - it.timeMs) / 1000 }
            debug(
                "frame ${w}x$h fixAge=${fixAge}s nav=${navNow != null} active=${activeNow != null} " +
                    "pos=${pos?.let { "%.5f,%.5f".format(it.lat, it.lon) }} zoom=${CarMapZoom.effective(navNow != null, zoomOffset)}",
            )
        }
        if (pos == null) {
            drawTopBanner(canvas, w, h, d, title = "Mencari lokasi GPS…", line1 = notice ?: "Jejak menunggu sinyal lokasi asli dari HP", line2 = null)
            return
        }

        val zoom = CarMapZoom.effective(navNow != null, zoomOffset)
        val world = 256.0 * (1 shl zoom)
        val cx = worldX(pos.lon, world)
        val cy = worldY(pos.lat, world)
        val anchorX = w / 2f
        val anchorY = if (navNow != null) h * 0.60f else h * 0.52f

        val p = navNow?.progress
        val moving = navNow != null && p?.arrived != true &&
            (navNow.speedKmh >= 4.0 || (p?.traveledM ?: 0.0) > 5.0)
        val bearing = if (moving) p?.bearingDeg?.toFloat() ?: 0f else 0f

        canvas.save()
        canvas.rotate(-bearing, anchorX, anchorY)

        // ---- OSM tiles
        val radius = sqrt((w * w + h * h).toDouble()) / 2.0 + 256.0
        val tileRadius = (radius / 256.0).toInt() + 1
        val cTx = floor(cx / 256.0).toInt()
        val cTy = floor(cy / 256.0).toInt()
        val maxTile = (1 shl zoom) - 1
        val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val placeholder = Paint().apply { color = TILE_PLACEHOLDER; style = Paint.Style.FILL }
        val dst = RectF()
        for (dy in -tileRadius..tileRadius) {
            val ty = cTy + dy
            if (ty < 0 || ty > maxTile) continue
            for (dx in -tileRadius..tileRadius) {
                val txRaw = cTx + dx
                val tx = ((txRaw % (maxTile + 1)) + (maxTile + 1)) % (maxTile + 1)
                val left = (txRaw * 256.0 - cx + anchorX).toFloat()
                val top = (ty * 256.0 - cy + anchorY).toFloat()
                dst.set(left, top, left + 256f, top + 256f)
                val bmp: Bitmap? = tiles.get(zoom, tx, ty)
                if (bmp != null) canvas.drawBitmap(bmp, null, dst, tilePaint) else canvas.drawRect(dst, placeholder)
            }
        }

        // ---- route (remaining bright + travelled muted)
        if (navNow != null && navNow.route.points.size >= 2) {
            val points = navNow.route.points
            val remaining = if (p != null) NavigationEngine.remainingPoints(points, p.traveledM, p.snapped) else points
            val traveled = if (p != null) NavigationEngine.traveledPoints(points, p.traveledM, p.snapped) else emptyList()
            if (traveled.size >= 2) {
                val path = buildPath(traveled, cx, cy, anchorX, anchorY, world)
                canvas.drawPath(path, strokePaint(TRAVELED, 7f * d))
            }
            if (remaining.size >= 2) {
                val path = buildPath(remaining, cx, cy, anchorX, anchorY, world)
                canvas.drawPath(path, strokePaint(Color.WHITE, 16f * d))
                canvas.drawPath(path, strokePaint(BLUE, 11f * d))
            }
            // destination marker (circle stays round while the map rotates)
            val dest = points.last()
            val dxs = (worldX(dest.lon, world) - cx + anchorX).toFloat()
            val dys = (worldY(dest.lat, world) - cy + anchorY).toFloat()
            canvas.drawCircle(dxs, dys, 12f * d, fillPaint(Color.WHITE))
            canvas.drawCircle(dxs, dys, 8f * d, fillPaint(CORAL))
        }
        canvas.restore()

        // ---- position marker at camera anchor: car icon while navigating, dot otherwise
        if (navNow != null) {
            drawCarMarker(canvas, anchorX, anchorY, d)
        } else {
            canvas.drawCircle(anchorX, anchorY, 14f * d, fillPaint(Color.WHITE))
            canvas.drawCircle(anchorX, anchorY, 9f * d, fillPaint(TEAL))
        }

        // ---- guidance banner
        if (navNow == null) {
            val tripText = activeNow?.let { a ->
                if (a.points.isEmpty()) "Perjalanan terdeteksi · mencari GPS"
                else "Auto-track merekam · ${formatDistance(a.distanceM)} · ${formatSpeed(a.currentSpeedKmh)}"
            }
            drawTopBanner(
                canvas = canvas,
                w = w,
                h = h,
                d = d,
                title = "Jejak · Auto-track aktif",
                line1 = notice ?: "Tekan \"Cari\" untuk memilih tujuan",
                line2 = tripText,
            )
            return
        }

        val arrived = p?.arrived == true
        val title: String
        val line1: String
        val line2: String
        when {
            navNow.rerouting -> {
                title = "Menghitung rute baru…"
                line1 = "Posisimu di luar rute menuju ${navNow.destination.name}"
                line2 = if (navNow.rerouteError != null) navNow.rerouteError else "Mengambil jalan asli dari OpenStreetMap"
            }
            arrived -> {
                title = "Tiba di tujuan"
                line1 = navNow.destination.name
                line2 = "Perjalanan tetap tercatat otomatis"
            }
            else -> {
                title = p?.nextInstruction ?: "Mengarahkan ke tujuan"
                val nextD = p?.nextDistanceM
                line1 = when {
                    nextD == null -> navNow.destination.name
                    nextD < 12.0 -> "Sekarang · ${navNow.destination.name}"
                    else -> "dalam ${formatDistance(nextD)} · ${navNow.destination.name}"
                }
                val remainingM = p?.remainingM ?: navNow.route.distanceM
                val remainingS = p?.remainingS ?: navNow.route.durationS
                val eta = formatTime(now + (remainingS * 1000.0).toLong())
                line2 = "sisa ${formatDistance(remainingM)} · ${formatDuration((remainingS * 1000.0).toLong())} · tiba $eta"
            }
        }
        drawTopBanner(canvas, w, h, d, title = title, line1 = line1, line2 = notice ?: line2)
    }

    private fun drawCarMarker(canvas: Canvas, x: Float, y: Float, d: Float) {
        canvas.drawCircle(x, y, 17f * d, fillPaint(Color.WHITE))
        val body = RectF(x - 6f * d, y - 12f * d, x + 6f * d, y + 12f * d)
        canvas.drawRoundRect(body, 4f * d, 4f * d, fillPaint(BLUE))
        val glass = fillPaint(0xFFCFE0FF.toInt())
        canvas.drawRoundRect(RectF(x - 4.2f * d, y - 7.2f * d, x + 4.2f * d, y - 1.2f * d), 2f * d, 2f * d, glass)
        canvas.drawRoundRect(RectF(x - 4.2f * d, y + 4f * d, x + 4.2f * d, y + 8.2f * d), 2f * d, 2f * d, glass)
        canvas.drawRect(x - 8f * d, y - 2f * d, x - 6f * d, y + 1.2f * d, fillPaint(BLUE))
        canvas.drawRect(x + 6f * d, y - 2f * d, x + 8f * d, y + 1.2f * d, fillPaint(BLUE))
    }

    private fun buildPath(points: List<LatLon>, cx: Double, cy: Double, ax: Float, ay: Float, world: Double): Path {
        val path = Path()
        points.forEachIndexed { i, pt ->
            val x = (worldX(pt.lon, world) - cx + ax).toFloat()
            val y = (worldY(pt.lat, world) - cy + ay).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    private fun strokePaint(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun drawTopBanner(canvas: Canvas, w: Int, h: Int, d: Float, title: String, line1: String?, line2: String?) {
        val margin = 16f * d
        val pad = 22f * d
        val titleSize = 30f * d
        val subSize = 22f * d
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = titleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = subSize
            typeface = Typeface.DEFAULT
        }
        // The host draws its action strip ("Cari", search + "Akhiri") over the top-right corner of
        // the map, so the banner stops short of it instead of having its text covered.
        val right = maxOf(w * 0.55f, w - margin - STRIP_RESERVE_DP * d).coerceAtMost(w - margin)
        val maxTextW = right - margin - pad * 2
        val titleLines = wrapText(title, titlePaint, maxTextW, 2)
        val subLines = buildList {
            if (!line1.isNullOrBlank()) addAll(wrapText(line1, subPaint, maxTextW, 1))
            if (!line2.isNullOrBlank()) addAll(wrapText(line2, subPaint, maxTextW, 1))
        }
        val titleLineH = titleSize * 1.22f
        val subLineH = subSize * 1.32f
        val contentH = titleLines.size * titleLineH + subLines.size * subLineH + (if (subLines.isNotEmpty()) 6f * d else 0f)
        val cardH = contentH + pad * 2
        val top = 14f * d
        val rect = RectF(margin, top, right, top + cardH)
        val radius = 26f * d
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }
        canvas.drawRoundRect(rect, radius, radius, bg)

        var y = top + pad + titleSize * 0.92f
        titleLines.forEach { line ->
            canvas.drawText(line, margin + pad, y, titlePaint)
            y += titleLineH
        }
        y += 6f * d
        y = y - subSize * 0.25f
        subLines.forEach { line ->
            canvas.drawText(line, margin + pad, y, subPaint)
            y += subLineH
        }
    }

    /** Wraps [text] into at most [maxLines] lines; a cut-off last line ends with an ellipsis. */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val lines = wrapLines(text, paint, maxWidth, maxLines)
        val shown = lines.joinToString(" ").replace(WHITESPACE, "")
        val full = text.replace(WHITESPACE, "")
        if (lines.isEmpty() || shown.length >= full.length) return lines
        var last = lines.last().trimEnd()
        while (last.isNotEmpty() && paint.measureText("$last…") > maxWidth) last = last.dropLast(1).trimEnd()
        return lines.dropLast(1) + "$last…"
    }

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isBlank() || maxWidth <= 0f) return emptyList()
        val words = text.trim().split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) {
                    lines += current.toString()
                    if (lines.size >= maxLines) return lines
                    current = StringBuilder()
                }
                // Hard-break a word that is longer than the whole line.
                var rest = word
                while (paint.measureText(rest) > maxWidth && rest.length > 1) {
                    val count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                    lines += rest.substring(0, count)
                    if (lines.size >= maxLines) return lines
                    rest = rest.substring(count)
                }
                current = StringBuilder(rest)
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) lines += current.toString()
        return lines
    }

    private fun worldX(lon: Double, world: Double): Double = (lon + 180.0) / 360.0 * world

    private fun worldY(lat: Double, world: Double): Double {
        val clamped = lat.coerceIn(-85.05, 85.05)
        val rad = Math.toRadians(clamped)
        return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / Math.PI) / 2.0 * world
    }

    companion object {
        /** Width kept clear on the right of the banner for the host's action strip. */
        private const val STRIP_RESERVE_DP = 210f
        private val WHITESPACE = Regex("\\s+")
        private const val MAP_BG = 0xFFEDE8DE.toInt()
        private const val TILE_PLACEHOLDER = 0xFFE2DCD0.toInt()
        private const val TEAL = 0xFF0E7C66.toInt()
        private const val BLUE = 0xFF1D4ED8.toInt()
        private const val CORAL = 0xFFE2573A.toInt()
        private const val TRAVELED = 0xFF8A928C.toInt()
    }
}
