package app.jejak.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.model.CarIcon
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat
import app.jejak.R
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.jejak.JejakApp
import app.jejak.data.NavigationUiState
import app.jejak.service.AutoTrackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Android Auto / Android Automotive entry point via the Android for Cars App
 * Library (navigation category). A destination can be searched on the car
 * screen ("Cari", see JejakCarSearchScreen) or on the phone; once navigation
 * starts, the car screen shows the real OSM map, route, next maneuver and ETA,
 * and reports trip metadata through NavigationManager for the cluster / heads-up display.
 */
class JejakCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = JejakCarSession()
}

class JejakCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = JejakCarScreen(carContext)
}

class JejakCarScreen(carContext: CarContext) : Screen(carContext) {
    private val app = carContext.applicationContext as JejakApp
    private val renderer = CarMapRenderer(carContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val navigationManager: NavigationManager? =
        runCatching { carContext.getCarService(NavigationManager::class.java) }.getOrNull()
    private var carNavActive = false

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            renderer.debug("surface available ${surfaceContainer.width}x${surfaceContainer.height}")
            renderer.attach(surfaceContainer)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            renderer.debug("surface destroyed")
            renderer.detach()
        }

        // Pinch on touch screens; a double tap arrives as scaleFactor 2 (car API level 2+).
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            renderer.pinch(scaleFactor)
        }
    }

    init {
        renderer.debug("car screen created")
        app.location.acquire(OWNER_CAR)
        AutoTrackService.ensureRunning(app)
        runCatching { carContext.getCarService(androidx.car.app.AppManager::class.java).setSurfaceCallback(surfaceCallback) }
        // navigationStarted() throws "No callback has been set" without this, so the car never
        // learned that Jejak was guiding (no trip info for the cluster / heads-up display).
        // The host calls onStopNavigation when another app starts guiding or the car asks to stop.
        runCatching {
            navigationManager?.setNavigationManagerCallback(object : NavigationManagerCallback {
                override fun onStopNavigation() {
                    app.navigation.finish()
                    runCatching { invalidate() }
                }
            })
        }.onFailure { renderer.debug("navigation callback failed: $it") }
        renderer.updateNav(app.navigation.state.value)
        renderer.updateFix(app.location.fix.value)
        renderer.updateActive(app.store.active.value)
        renderer.updateBackgroundLocationAllowed(app.location.hasBackgroundPermission())

        scope.launch {
            app.navigation.state.collect { state -> onNavState(state) }
        }
        scope.launch {
            app.location.fix.collect { fix ->
                renderer.updateFix(fix)
                renderer.updateBackgroundLocationAllowed(app.location.hasBackgroundPermission())
            }
        }
        scope.launch {
            app.store.active.collect { active -> renderer.updateActive(active) }
        }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // The permission may have been granted on the phone while the car screen was away.
                renderer.updateBackgroundLocationAllowed(app.location.hasBackgroundPermission())
            }

            override fun onDestroy(owner: LifecycleOwner) {
                scope.cancel()
                renderer.detach()
                if (carNavActive) runCatching { navigationManager?.navigationEnded() }
                carNavActive = false
                // Must come after navigationEnded(): clearing the callback while navigating throws.
                runCatching { navigationManager?.clearNavigationManagerCallback() }
                app.location.release(OWNER_CAR)
            }
        })
    }

    private fun onNavState(state: NavigationUiState?) {
        if ((state != null) != carNavActive) renderer.debug("navigation ${if (state != null) "started" else "ended"}")
        renderer.updateNav(state)
        val nm = navigationManager
        if (state != null) {
            runCatching {
                if (!carNavActive) {
                    nm?.navigationStarted()
                    carNavActive = true
                }
                nm?.updateTrip(buildTrip(state))
            }.onFailure { renderer.debug("car navigation update failed: $it") }
        } else if (carNavActive) {
            runCatching { nm?.navigationEnded() }
            carNavActive = false
        }
        runCatching { invalidate() }
    }

    override fun onGetTemplate(): Template {
        // The surface callback is registered once, in init. Registering it again here made the
        // host hand over a new surface on every template refresh (every GPS update while
        // navigating), and the map froze on the last frame it managed to draw.
        val state = app.navigation.state.value
        val builder = NavigationTemplate.Builder()
        // NavigationTemplate always needs an action strip (build() throws without one),
        // and allows only one titled action: "Cari" while idle, "Akhiri" (plus a search icon) while navigating.
        val strip = ActionStrip.Builder()
        if (state != null) {
            strip.addAction(
                Action.Builder()
                    .setIcon(carIcon(R.drawable.ic_car_search))
                    .setOnClickListener { openSearch() }
                    .build()
            )
            strip.addAction(
                Action.Builder()
                    .setTitle("Akhiri")
                    .setOnClickListener {
                        app.navigation.finish()
                        runCatching { invalidate() }
                    }
                    .build()
            )
        } else {
            strip.addAction(
                Action.Builder()
                    .setTitle("Cari")
                    .setIcon(carIcon(R.drawable.ic_car_search))
                    .setOnClickListener { openSearch() }
                    .build()
            )
        }
        builder.setActionStrip(strip.build())
        // Map buttons (icon-only) need car API level 2; older hosts simply get no zoom buttons.
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_2) {
            builder.setMapActionStrip(
                ActionStrip.Builder()
                    .addAction(
                        Action.Builder()
                            .setIcon(carIcon(R.drawable.ic_car_zoom_in))
                            .setOnClickListener { zoom(+1) }
                            .build()
                    )
                    .addAction(
                        Action.Builder()
                            .setIcon(carIcon(R.drawable.ic_car_zoom_out))
                            .setOnClickListener { zoom(-1) }
                            .build()
                    )
                    .build()
            )
        }
        if (state != null) builder.setDestinationTravelEstimate(destinationEstimate(state))
        return builder.build()
    }

    private fun carIcon(res: Int): CarIcon = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    private fun zoom(delta: Int) {
        val atLimit = if (delta > 0) !renderer.canZoomIn() else !renderer.canZoomOut()
        if (atLimit) {
            val text = if (delta > 0) "Sudah zoom paling dekat" else "Sudah zoom paling jauh"
            CarToast.makeText(carContext, text, CarToast.LENGTH_SHORT).show()
            return
        }
        renderer.zoomBy(delta)
    }

    private fun openSearch() {
        screenManager.push(JejakCarSearchScreen(carContext))
    }

    private fun destinationEstimate(state: NavigationUiState): TravelEstimate {
        val p = state.progress
        val remainingM = p?.remainingM ?: state.route.distanceM
        val remainingS = p?.remainingS ?: state.route.durationS
        return travelEstimate(remainingM, remainingS)
    }

    private fun buildTrip(state: NavigationUiState): Trip {
        val p = state.progress
        val remainingM = p?.remainingM ?: state.route.distanceM
        val remainingS = p?.remainingS ?: state.route.durationS
        val destination = Destination.Builder()
            .setName(state.destination.name)
            .apply { if (state.destination.detail.isNotBlank()) setAddress(state.destination.detail) }
            .build()
        val builder = Trip.Builder().addDestination(destination, travelEstimate(remainingM, remainingS))
        if (p != null) {
            val stepS = if (remainingM > 1.0) remainingS * (p.nextDistanceM / remainingM) else 0.0
            val step = Step.Builder(p.nextInstruction)
                .setManeuver(Maneuver.Builder(carManeuverType(p.nextType, p.nextModifier)).build())
                .build()
            builder.addStep(step, travelEstimate(p.nextDistanceM, stepS))
        }
        return builder.build()
    }

    private fun travelEstimate(meters: Double, seconds: Double): TravelEstimate {
        val safeSeconds = seconds.coerceAtLeast(0.0)
        val eta = ZonedDateTime.now().plusSeconds(safeSeconds.toLong().coerceAtLeast(1L))
        val distance = if (meters >= 1000.0) {
            Distance.create(meters / 1000.0, Distance.UNIT_KILOMETERS)
        } else {
            Distance.create(meters.coerceAtLeast(0.0), Distance.UNIT_METERS)
        }
        return TravelEstimate.Builder(distance, DateTimeWithZone.create(eta))
            .setRemainingTimeSeconds(safeSeconds.toLong().coerceAtLeast(0L))
            .build()
    }

    private fun carManeuverType(type: String?, modifier: String?): Int {
        val mod = modifier.orEmpty()
        return when (type) {
            "arrive" -> Maneuver.TYPE_DESTINATION
            "depart" -> Maneuver.TYPE_DEPART
            "roundabout", "rotary", "exit roundabout", "exit rotary" -> Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW
            "merge" -> if (mod.contains("left")) Maneuver.TYPE_MERGE_LEFT else Maneuver.TYPE_MERGE_RIGHT
            "fork" -> if (mod.contains("left")) Maneuver.TYPE_FORK_LEFT else Maneuver.TYPE_FORK_RIGHT
            "ramp", "on ramp" -> if (mod.contains("left")) Maneuver.TYPE_ON_RAMP_NORMAL_LEFT else Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT
            "off ramp" -> if (mod.contains("left")) Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT else Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
            "uturn" -> Maneuver.TYPE_U_TURN_RIGHT
            "turn", "continue", "new name", "end of road" -> when (mod) {
                "sharp left" -> Maneuver.TYPE_TURN_SHARP_LEFT
                "sharp right" -> Maneuver.TYPE_TURN_SHARP_RIGHT
                "slight left" -> Maneuver.TYPE_TURN_SLIGHT_LEFT
                "slight right" -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
                "left" -> Maneuver.TYPE_TURN_NORMAL_LEFT
                "right" -> Maneuver.TYPE_TURN_NORMAL_RIGHT
                else -> Maneuver.TYPE_STRAIGHT
            }
            else -> Maneuver.TYPE_STRAIGHT
        }
    }

    companion object {
        private const val OWNER_CAR = "car"
    }
}
