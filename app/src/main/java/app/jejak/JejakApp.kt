package app.jejak

import android.app.Application
import app.jejak.data.JejakStore
import app.jejak.data.MapServices
import app.jejak.location.LocationController
import app.jejak.navigation.NavigationController
import app.jejak.service.AutoTrackState
import app.jejak.service.DepartureStore
import app.jejak.service.ReportScheduler
import org.osmdroid.config.Configuration
import java.io.File

class JejakApp : Application() {

    lateinit var store: JejakStore
        private set
    lateinit var services: MapServices
        private set
    lateinit var location: LocationController
        private set
    lateinit var navigation: NavigationController
        private set

    override fun onCreate() {
        super.onCreate()
        AutoTrackState.init(this)
        ReportScheduler.scheduleAll(this)
        DepartureStore.init(this)
        store = JejakStore(this)
        services = MapServices(BuildConfig.GOOGLE_MAPS_API_KEY)
        location = LocationController(this, services)
        navigation = NavigationController(
            app = this,
            services = services,
            location = location,
            activeTrip = { store.active.value },
            store = store,
        )

        // osmdroid: identify the app to OSM tile servers and keep tiles app-private.
        Configuration.getInstance().userAgentValue = packageName
        val base = File(filesDir, "osmdroid").apply { mkdirs() }
        Configuration.getInstance().osmdroidBasePath = base
        Configuration.getInstance().osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
    }
}
