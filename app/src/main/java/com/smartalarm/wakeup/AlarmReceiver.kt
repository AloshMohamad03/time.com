package com.smartalarm.wakeup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val stageNum = intent.getIntExtra(AlarmScheduler.EXTRA_STAGE, 1)
        val isTest = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)

        val serviceIntent = Intent(context, AlarmForegroundService::class.java).apply {
            action = AlarmForegroundService.ACTION_START
            putExtra(AlarmScheduler.EXTRA_STAGE, stageNum)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }
}
