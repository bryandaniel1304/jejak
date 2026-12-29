package app.jejak.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import app.jejak.data.AutoTrackPolicy

/**
 * Brings the auto tracker back quickly after the system kills it.
 *
 * START_STICKY is not enough on Samsung One UI: after a low-memory kill the system often never
 * restarts the service (it stays listed with no process), so Jejak would only come back when the
 * user opened it. This alarm outlives the process and fires every
 * [AutoTrackPolicy.WATCHDOG_INTERVAL_MS]; when the tracker is not running it is started again.
 *
 * Exact while-idle alarms need the "Alarms & reminders" special access (SCHEDULE_EXACT_ALARM).
 * Without it the alarm is inexact and the tracker may come back later.
 */
class AutoTrackWatchdog : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WATCHDOG) return
        // Without location access the tracker cannot run: stop re-arming until it is started again.
        if (!AutoTrackService.hasLocationPermission(context)) return
        schedule(context)
        if (!AutoTrackService.running) AutoTrackService.ensureRunning(context)
    }

    companion object {
        private const val ACTION_WATCHDOG = "app.jejak.action.AUTO_TRACK_WATCHDOG"

        /** Arms (or re-arms) the next check. */
        fun schedule(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, AutoTrackWatchdog::class.java).setAction(ACTION_WATCHDOG),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val at = SystemClock.elapsedRealtime() + AutoTrackPolicy.WATCHDOG_INTERVAL_MS
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            runCatching {
                if (exact) {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
                } else {
                    alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
                }
            }
        }
    }
}
