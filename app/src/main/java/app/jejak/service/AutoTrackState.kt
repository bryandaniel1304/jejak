package app.jejak.service

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-wide auto-track status shared by the service and the UI. */
object AutoTrackState {
    const val PREFS = "jejak_prefs"
    const val KEY_MANUAL = "auto_track_enabled"

    /** True while the phone is projected to Android Auto or running Android Automotive. */
    val aaConnected = MutableStateFlow(false)

    /** Manual switch on Beranda; default on, so Android Auto connection alone enables tracking. */
    val manualEnabled = MutableStateFlow(true)

    fun init(context: Context) {
        manualEnabled.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_MANUAL, true)
    }

    fun setManual(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_MANUAL, enabled).apply()
        manualEnabled.value = enabled
    }
}
