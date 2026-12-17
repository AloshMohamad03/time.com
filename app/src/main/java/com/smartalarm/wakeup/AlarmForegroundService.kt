package com.smartalarm.wakeup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat

class AlarmForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.smartalarm.wakeup.ACTION_START_ALARM"
        const val ACTION_STOP = "com.smartalarm.wakeup.ACTION_STOP_ALARM"

        private const val NOTIF_ID = 7701
        private const val CH_STAGE_1 = "alarm_stage_1"
        private const val CH_STAGE_2 = "alarm_stage_2"
        private const val CH_STAGE_3 = "alarm_stage_3"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaPlayer: MediaPlayer? = null
    private val synthesizer = SoundSynthesizer()
    private var vibrator: Vibrator? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAlerts()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val stageNum = intent?.getIntExtra(AlarmScheduler.EXTRA_STAGE, 1) ?: 1
                val isTest = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false) ?: false
                val stage = AlarmStage.fromNumber(stageNum)

                acquireWakeLock()
                val notification = buildAlarmNotification(stage, isTest)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIF_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIF_ID, notification)
                }

                val activityIntent = Intent(this, AlarmActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    putExtra(AlarmScheduler.EXTRA_STAGE, stage.number)
                    putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
                }
                try {
                    startActivity(activityIntent)
                } catch (_: Exception) {
                    // Fallback handled by notification fullScreenIntent
                }

                startSoundAndVibration(stage)
                return START_STICKY
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Sound and vibration are disabled on the channel itself so this service
        // guarantees exact per-stage control (Stage 1 = ZERO vibration).
        val channels = listOf(
            CH_STAGE_1 to getString(R.string.channel_stage1_name),
            CH_STAGE_2 to getString(R.string.channel_stage2_name),
            CH_STAGE_3 to getString(R.string.channel_stage3_name)
        )
        for ((id, name) in channels) {
            val ch = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                vibrationPattern = null
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildAlarmNotification(stage: AlarmStage, isTest: Boolean): Notification {
        val channelId = when (stage) {
            AlarmStage.STAGE_1 -> CH_STAGE_1
            AlarmStage.STAGE_2 -> CH_STAGE_2
            AlarmStage.STAGE_3 -> CH_STAGE_3
        }
        val title = when (stage) {
            AlarmStage.STAGE_1 -> "التنبيه الأول — صوت هادئ فقط"
            AlarmStage.STAGE_2 -> "التنبيه الثاني — اهتزاز قوي"
            AlarmStage.STAGE_3 -> "التنبيه الثالث — الإنذار الأقصى"
        }
        val text = if (isTest) "وضع التجربة للمرحلة ${stage.number}" else {
            val label = AlarmPrefs.getLabel(this)
            if (label.isNotEmpty()) label else "اضغط لفتح شاشة المنبه"
        }

        val fullScreenIntent = Intent(this, AlarmActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(AlarmScheduler.EXTRA_STAGE, stage.number)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            900 + stage.number,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_alarm_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .build()
    }

    private fun startSoundAndVibration(stage: AlarmStage) {
        stopMediaAndVibration()
        boostVolumeIfNeeded(stage)
        requestAlarmAudioFocus()

        val customUriStr = AlarmPrefs.getSoundUri(this, stage)
        var startedCustom = false
        if (!customUriStr.isNullOrBlank()) {
            try {
                val uri = Uri.parse(customUriStr)
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(this@AlarmForegroundService, uri)
                    setVolume(1.0f, 1.0f)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
                startedCustom = true
            } catch (_: Exception) {
                startedCustom = false
            }
        }
        if (!startedCustom) {
            synthesizer.start(stage)
        }

        when (stage) {
            AlarmStage.STAGE_1 -> {
                vibrator?.cancel()
            }
            AlarmStage.STAGE_2 -> {
                startVibration(
                    timings = longArrayOf(0, 700, 350, 700, 350),
                    amplitudes = intArrayOf(0, 255, 0, 255, 0)
                )
            }
            AlarmStage.STAGE_3 -> {
                startVibration(
                    timings = longArrayOf(0, 1200, 110, 900, 90, 1400, 90),
                    amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0)
                )
            }
        }
    }

    private fun startVibration(timings: LongArray, amplitudes: IntArray) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val effect = VibrationEffect.createWaveform(timings, amplitudes, 0)
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(timings, amplitudes, 0)
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, attrs)
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(timings, 0, attrs)
            }
        } catch (_: Exception) {
        }
    }

    private fun boostVolumeIfNeeded(stage: AlarmStage) {
        if (!AlarmPrefs.isBoostVolume(this)) return
        if (stage == AlarmStage.STAGE_1) return
        val am = audioManager ?: return
        try {
            val current = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val target = if (stage == AlarmStage.STAGE_2) {
                maxOf(current, (max * 0.85).toInt())
            } else {
                max
            }
            AlarmPrefs.savePrevAlarmVolume(this, current)
            am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (_: SecurityException) {
        }
    }

    private fun restoreVolume() {
        val prev = AlarmPrefs.consumePrevAlarmVolume(this)
        if (prev >= 0) {
            try {
                audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            } catch (_: SecurityException) {
            }
        }
    }

    private fun requestAlarmAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SmartAlarm::RingingWakeLock"
        ).apply {
            acquire(20 * 60 * 1000L)
        }
    }

    private fun stopMediaAndVibration() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null
        synthesizer.stop()
        vibrator?.cancel()
    }

    private fun stopAllAlerts() {
        stopMediaAndVibration()
        abandonAudioFocus()
        restoreVolume()
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stopAllAlerts()
        super.onDestroy()
    }
}
