package com.smartalarm.wakeup

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

object AlarmScheduler {
    private const val REQUEST_CODE_ALARM = 1001
    private const val REQUEST_CODE_TEST = 1002
    const val EXTRA_STAGE = "extra_stage"
    const val EXTRA_IS_TEST = "extra_is_test"

    fun computeNextTriggerMs(hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis() + 1000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun scheduleMainAlarm(ctx: Context, hour: Int, minute: Int): Long {
        val triggerAt = computeNextTriggerMs(hour, minute)
        scheduleAt(ctx, triggerAt, AlarmStage.STAGE_1, inSafetyNet = false)
        return triggerAt
    }

    fun scheduleAt(
        ctx: Context,
        triggerAtMs: Long,
        stage: AlarmStage,
        inSafetyNet: Boolean
    ) {
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_STAGE, stage.number)
            putExtra(EXTRA_IS_TEST, false)
        }
        val pi = PendingIntent.getBroadcast(
            ctx,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = Intent(ctx, MainActivity::class.java)
        val showPi = PendingIntent.getActivity(
            ctx,
            REQUEST_CODE_ALARM,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showPi), pi)
        AlarmPrefs.setScheduledState(ctx, true, triggerAtMs, stage, inSafetyNet)
    }

    fun scheduleTestAlarm(ctx: Context, stage: AlarmStage, delayMs: Long = 3000L) {
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + delayMs
        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_STAGE, stage.number)
            putExtra(EXTRA_IS_TEST, true)
        }
        val pi = PendingIntent.getBroadcast(
            ctx,
            REQUEST_CODE_TEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = Intent(ctx, MainActivity::class.java)
        val showPi = PendingIntent.getActivity(
            ctx,
            REQUEST_CODE_TEST,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showPi), pi)
    }

    fun cancelAll(ctx: Context) {
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, AlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
        pi.cancel()
        AlarmPrefs.clearActiveState(ctx)
    }
}
