package app.jejak.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.jejak.MainActivity
import app.jejak.R
import app.jejak.data.DepartureReminder
import app.jejak.data.formatDuration
import app.jejak.data.formatTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persists upcoming departure reminders in SharedPreferences and schedules their alarms. */
object DepartureStore {
    private const val PREFS = "jejak_prefs"
    private const val KEY = "departure_reminders"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _reminders = MutableStateFlow<List<DepartureReminder>>(emptyList())
    val reminders: StateFlow<List<DepartureReminder>> = _reminders.asStateFlow()

    fun init(context: Context) {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        val loaded = runCatching { raw?.let { json.decodeFromString<List<DepartureReminder>>(it) } }.getOrNull().orEmpty()
        _reminders.value = loaded.filter { it.departAtMs > System.currentTimeMillis() - 10 * 60_000L }.sortedBy { it.departAtMs }
        rescheduleAll(context)
    }

    fun add(context: Context, reminder: DepartureReminder) {
        _reminders.value = (_reminders.value + reminder).sortedBy { it.departAtMs }
        persist(context)
        scheduleAlarm(context, reminder)
    }

    fun remove(context: Context, id: String) {
        _reminders.value = _reminders.value.filterNot { it.id == id }
        persist(context)
        cancelAlarm(context, id)
    }

    fun rescheduleAll(context: Context) {
        _reminders.value.forEach { scheduleAlarm(context, it) }
    }

    private fun persist(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.encodeToString(_reminders.value)).apply()
    }

    private fun pendingIntent(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            id.hashCode(),
            Intent(context, DepartureAlarmReceiver::class.java).setAction(DepartureAlarmReceiver.ACTION_DEPART).putExtra("id", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun scheduleAlarm(context: Context, reminder: DepartureReminder) {
        runCatching {
            val am = context.getSystemService(AlarmManager::class.java)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.departAtMs, pendingIntent(context, reminder.id))
        }
    }

    private fun cancelAlarm(context: Context, id: String) {
        runCatching { context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, id)) }
    }
}

class DepartureAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_DEPART) return
        val id = intent.getStringExtra("id").orEmpty()
        val reminder = DepartureStore.reminders.value.firstOrNull { it.id == id } ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channelId = "jejak_berangkat"
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Pengingat berangkat", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Waktunya berangkat ke tujuan agar tiba tepat waktu"
                }
            )
        }
        val open = PendingIntent.getActivity(
            context, 4400, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val travel = formatDuration((reminder.travelDurationS * 1000.0).toLong().coerceAtLeast(60_000L))
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle("Waktunya berangkat ke ${reminder.destName}")
            .setContentText("Target tiba ${formatTime(reminder.arriveAtMs)} · perjalanan ± $travel" +
                if (reminder.bufferMin > 0) " + buffer ${reminder.bufferMin} mnt" else "")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Target tiba ${formatTime(reminder.arriveAtMs)}. Estimasi Google Routes ± $travel" +
                (if (reminder.bufferMin > 0) " + buffer ${reminder.bufferMin} mnt" else "") +
                ". Buka Jejak → Peta untuk mulai navigasi."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(4400 + id.hashCode(), notif) }
        DepartureStore.remove(context, id)
    }

    companion object {
        const val ACTION_DEPART = "app.jejak.action.DEPARTURE_REMINDER"
    }
}
