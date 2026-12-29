package app.jejak.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.jejak.JejakApp
import app.jejak.MainActivity
import app.jejak.R
import app.jejak.data.FlazzCard
import app.jejak.data.FlazzCards
import app.jejak.data.FlazzCheck
import app.jejak.data.ReportGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object ReportNotifier {
    const val CHANNEL_ID = "jejak_laporan"
    const val NOTIF_WEEKLY = 4301
    const val NOTIF_MONTHLY = 4302
    const val NOTIF_FLAZZ_CHECK = 4303
    private const val CHECK_CHANNEL_ID = "jejak_cek_flazz"

    /** Weekly reminder to type in the real card balances. Silent unless the user gives the channel a sound. */
    fun postFlazzCheck(context: Context, cards: List<FlazzCard>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHECK_CHANNEL_ID, "Pengingat cek saldo Flazz", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tiap Minggu malam: isi saldo asli kartu Flazz di Jejak"
                setSound(null, null)
                enableVibration(false)
            }
        )
        val openIntent = PendingIntent.getActivity(
            context, NOTIF_FLAZZ_CHECK,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val how = "Buka Uang → Cek saldo mingguan, lalu isi saldo asli kartunya."
        val notif = NotificationCompat.Builder(context, CHECK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle("Waktunya cek saldo Flazz")
            .setContentText(how)
            .setStyle(NotificationCompat.BigTextStyle().bigText(how + cards.joinToString("") { "\n• ${it.text} di Jejak" }))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openIntent)
            .build()
        manager.notify(NOTIF_FLAZZ_CHECK, notif)
    }

    fun post(context: Context, id: Int, title: String, lines: List<String>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Laporan mingguan & bulanan", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Ringkasan perjalanan, bensin, dan Flazz otomatis dari Jejak"
                }
            )
        }
        val openIntent = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val big = lines.joinToString("\n") { "• $it" }
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle(title)
            .setContentText(lines.firstOrNull() ?: "Laporan Jejak siap dibuka")
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openIntent)
            .build()
        manager.notify(id, notif)
    }
}

class ReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val action = intent?.action
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = appContext as? JejakApp ?: return@launch
                app.store.awaitLoaded()
                val bundle = app.store.exportBundle()
                if (action == ReportScheduler.ACTION_FLAZZ_CHECK) {
                    val due = FlazzCheck.dueCards(
                        app.store.flazzCards(),
                        FlazzCards.ledgers(bundle.flazz, bundle.trips, bundle.carProfiles),
                        System.currentTimeMillis(),
                    )
                    if (due.isNotEmpty()) ReportNotifier.postFlazzCheck(appContext, due)
                } else if (action == ReportScheduler.ACTION_MONTHLY) {
                    val report = ReportGenerator.monthly(bundle)
                    ReportNotifier.post(appContext, ReportNotifier.NOTIF_MONTHLY, "Laporan bulanan Jejak · ${report.periodLabel}", report.insights.take(4))
                } else {
                    val report = ReportGenerator.weekly(bundle)
                    ReportNotifier.post(appContext, ReportNotifier.NOTIF_WEEKLY, "Laporan mingguan Jejak · ${report.periodLabel}", report.insights.take(4))
                }
                ReportScheduler.scheduleAll(appContext)
            } catch (_: Throwable) {
                // Never crash the receiver; next schedule still re-arms in finally through scheduleAll below.
            } finally {
                runCatching { ReportScheduler.scheduleAll(appContext) }
                pending.finish()
            }
        }
    }
}

object ReportScheduler {
    const val ACTION_WEEKLY = "app.jejak.action.REPORT_WEEKLY"
    const val ACTION_MONTHLY = "app.jejak.action.REPORT_MONTHLY"
    const val ACTION_FLAZZ_CHECK = "app.jejak.action.FLAZZ_CHECK"
    private const val REQ_FLAZZ_CHECK = 4303
    private const val REQ_WEEKLY = 4301
    private const val REQ_MONTHLY = 4302

    fun scheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        schedule(context, ACTION_WEEKLY, REQ_WEEKLY, ReportGenerator.nextWeeklyTrigger(now))
        schedule(context, ACTION_MONTHLY, REQ_MONTHLY, ReportGenerator.nextMonthlyTrigger(now))
        schedule(context, ACTION_FLAZZ_CHECK, REQ_FLAZZ_CHECK, FlazzCheck.nextReminder(now))
    }

    private fun schedule(context: Context, action: String, req: Int, triggerAt: Long) {
        runCatching {
            val am = context.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getBroadcast(
                context, req,
                Intent(context, ReportReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }
}
