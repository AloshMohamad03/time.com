package com.smartalarm.wakeup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            if (!AlarmPrefs.isActive(context)) return

            val savedTime = AlarmPrefs.getScheduledAt(context)
            val stage = AlarmPrefs.getPendingStage(context)
            val inSafety = AlarmPrefs.isInSafetyNet(context)
            val now = System.currentTimeMillis()

            val triggerAt = if (savedTime > now + 2000L) savedTime else now + 5000L
            AlarmScheduler.scheduleAt(context, triggerAt, stage, inSafety)
        }
    }
}
