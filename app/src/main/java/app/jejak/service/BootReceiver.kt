package app.jejak.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the always-on auto tracker after reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReportScheduler.scheduleAll(context)
        DepartureStore.rescheduleAll(context)
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            -> AutoTrackService.ensureRunning(context)
        }
    }
}
