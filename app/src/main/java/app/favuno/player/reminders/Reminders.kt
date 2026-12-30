package app.favuno.player.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.favuno.player.FavunoApp
import app.favuno.player.MainActivity
import app.favuno.player.R
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.db.ReminderEntity
import app.favuno.player.data.prefs.SettingsStore
import app.favuno.player.ui.Formats
import kotlinx.coroutines.launch

class ReminderManager(private val context: Context, private val db: FavunoDatabase, private val settings: SettingsStore, private val now: () -> Long = System::currentTimeMillis) {
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    fun canNotify(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    fun canBeExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    /** Liefert true, wenn danach eine Erinnerung besteht. */
    suspend fun toggle(item: ReminderEntity): Boolean {
        val old = db.user().reminder(item.sourceId, item.channelKey, item.start)
        if (old != null) { remove(old.id); return false }
        schedule(item.copy(id = db.user().addReminder(item)))
        return true
    }

    suspend fun remove(id: Long) { db.user().deleteReminder(id); alarms.cancel(intent(id)) }

    /** Vor dem Loeschen einer Quelle aufrufen, damit keine Alarme uebrig bleiben. */
    suspend fun cancelFor(sourceId: Long) = db.user().remindersOf(sourceId).forEach { alarms.cancel(intent(it.id)) }

    /** Nach Neustart, Update, Zeitumstellung oder geaenderter Vorlaufzeit. */
    suspend fun rescheduleAll() { db.user().deletePastReminders(now()); db.user().pendingReminders(now()).forEach { schedule(it) } }

    @SuppressLint("MissingPermission") // canBeExact prueft die Berechtigung
    private suspend fun schedule(item: ReminderEntity) {
        val at = maxOf(item.start - settings.current().reminderLeadMinutes * 60_000L, now() + 1_000)
        if (canBeExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(item.id)) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(item.id))
    }

    private fun intent(id: Long) = PendingIntent.getBroadcast(context, id.toInt(), Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    @SuppressLint("MissingPermission") // canNotify prueft die Berechtigung
    suspend fun fire(id: Long) {
        val item = db.user().reminder(id) ?: return
        if (item.stop <= now() || !canNotify()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminders_title), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, id.toInt(), Intent(context, MainActivity::class.java).putExtra(EXTRA_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        NotificationManagerCompat.from(context).notify(
            id.toInt(),
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.favuno_mono_small).setColor(context.getColor(R.color.favuno_accent)).setContentTitle(item.title)
                .setContentText(context.getString(R.string.reminder_notification, item.channelName, Formats.time(item.start))).setContentIntent(open).setAutoCancel(true)
                .setTimeoutAfter(item.stop - now()).setCategory(NotificationCompat.CATEGORY_REMINDER).build(),
        )
    }

    companion object { const val EXTRA_ID = "reminder"; private const val CHANNEL = "reminders" }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FavunoApp
        val pending = goAsync()
        app.container.scope.launch {
            try {
                val id = intent.getLongExtra(ReminderManager.EXTRA_ID, -1)
                if (id >= 0) app.container.reminders.fire(id)
            } finally { pending.finish() }
        }
    }
}

class RescheduleReceiver : BroadcastReceiver() {
    private val actions = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in actions) return
        val app = context.applicationContext as FavunoApp
        val pending = goAsync()
        app.container.scope.launch { try { app.container.reminders.rescheduleAll() } finally { pending.finish() } }
    }
}
