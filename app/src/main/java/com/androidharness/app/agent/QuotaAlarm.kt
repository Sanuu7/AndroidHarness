package com.androidharness.app.agent

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.androidharness.app.HarnessApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Wakes the phone for a goal's next try, so it can sleep instead of holding a wake lock for hours. */
internal object QuotaAlarm {
    const val EXTRA_SESSION = "session_id"

    fun set(context: Context, sessionId: String, at: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = intent(context, sessionId)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } catch (_: SecurityException) {
            // The user took the exact alarm permission back between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    fun cancel(context: Context, sessionId: String) {
        context.getSystemService(AlarmManager::class.java)?.cancel(intent(context, sessionId))
    }

    private fun intent(context: Context, sessionId: String): PendingIntent = PendingIntent.getBroadcast(
        context, sessionId.hashCode(),
        Intent(context, QuotaAlarmReceiver::class.java).putExtra(EXTRA_SESSION, sessionId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class QuotaAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? HarnessApp ?: return
        val sessionId = intent.getStringExtra(QuotaAlarm.EXTRA_SESSION) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            // Android keeps the phone awake until finish(), long enough for the run to take its own wake lock.
            try { app.container.runManager.onQuotaAlarm(sessionId) } finally { pending.finish() }
        }
    }
}
