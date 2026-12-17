package com.smartalarm.wakeup

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.smartalarm.wakeup.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var pickingForStage: AlarmStage = AlarmStage.STAGE_1

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionsUi()
        }

    private val audioPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                val name = resolveDisplayName(uri) ?: "ملف صوتي مخصص"
                AlarmPrefs.setSound(this, pickingForStage, uri.toString(), name)
                refreshSoundsUi()
                Toast.makeText(
                    this,
                    "تم حفظ الصوت للمرحلة ${pickingForStage.number}: $name",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        binding.etAlarmLabel.setText(AlarmPrefs.getLabel(this))
        binding.switchBoostVolume.isChecked = AlarmPrefs.isBoostVolume(this)

        setupListeners()
        refreshAllUi()
    }

    override fun onResume() {
        super.onResume()
        refreshAllUi()
    }

    private fun setupListeners() {
        binding.btnPickTime.setOnClickListener { showTimePicker() }
        binding.tvSelectedTime.setOnClickListener { showTimePicker() }

        binding.btnActivateAlarm.setOnClickListener {
            AlarmPrefs.setLabel(this, binding.etAlarmLabel.text.toString())
            if (!ensureExactAlarmPermission()) return@setOnClickListener
            val h = AlarmPrefs.getHour(this)
            val m = AlarmPrefs.getMinute(this)
            val triggerAt = AlarmScheduler.scheduleMainAlarm(this, h, m)
            val fmt = SimpleDateFormat("HH:mm", Locale.US)
            Toast.makeText(
                this,
                "تم تفعيل المنبه للساعة ${fmt.format(Date(triggerAt))} (بصوت فقط في المرحلة 1).",
                Toast.LENGTH_LONG
            ).show()
            refreshStatusUi()
        }

        binding.btnCancelActive.setOnClickListener {
            AlarmScheduler.cancelAll(this)
            try {
                stopService(Intent(this, AlarmForegroundService::class.java).apply {
                    action = AlarmForegroundService.ACTION_STOP
                })
            } catch (_: Exception) {
            }
            Toast.makeText(this, "تم إلغاء المنبه ووضع الأمان بالكامل.", Toast.LENGTH_SHORT).show()
            refreshStatusUi()
        }

        binding.btnEscMinus.setOnClickListener {
            AlarmPrefs.setEscalationMinutes(this, AlarmPrefs.getEscalationMinutes(this) - 1)
            refreshIntervalsUi()
        }
        binding.btnEscPlus.setOnClickListener {
            AlarmPrefs.setEscalationMinutes(this, AlarmPrefs.getEscalationMinutes(this) + 1)
            refreshIntervalsUi()
        }

        binding.btnSnoozeMinus.setOnClickListener {
            AlarmPrefs.setSnoozeMinutes(this, AlarmPrefs.getSnoozeMinutes(this) - 1)
            refreshIntervalsUi()
        }
        binding.btnSnoozePlus.setOnClickListener {
            AlarmPrefs.setSnoozeMinutes(this, AlarmPrefs.getSnoozeMinutes(this) + 1)
            refreshIntervalsUi()
        }

        binding.switchBoostVolume.setOnCheckedChangeListener { _, isChecked ->
            AlarmPrefs.setBoostVolume(this, isChecked)
        }

        binding.btnPickSound1.setOnClickListener { openAudioPicker(AlarmStage.STAGE_1) }
        binding.btnPickSound2.setOnClickListener { openAudioPicker(AlarmStage.STAGE_2) }
        binding.btnPickSound3.setOnClickListener { openAudioPicker(AlarmStage.STAGE_3) }

        binding.btnClearSound1.setOnClickListener {
            AlarmPrefs.setSound(this, AlarmStage.STAGE_1, null, null)
            refreshSoundsUi()
        }
        binding.btnClearSound2.setOnClickListener {
            AlarmPrefs.setSound(this, AlarmStage.STAGE_2, null, null)
            refreshSoundsUi()
        }
        binding.btnClearSound3.setOnClickListener {
            AlarmPrefs.setSound(this, AlarmStage.STAGE_3, null, null)
            refreshSoundsUi()
        }

        binding.btnTest1.setOnClickListener { triggerTest(AlarmStage.STAGE_1) }
        binding.btnTest2.setOnClickListener { triggerTest(AlarmStage.STAGE_2) }
        binding.btnTest3.setOnClickListener { triggerTest(AlarmStage.STAGE_3) }

        binding.btnPermNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    openAppNotificationSettings()
                } else {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                openAppNotificationSettings()
            }
        }
        binding.btnPermExact.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    Toast.makeText(this, "فعّل صلاحية المنبه الدقيق من إعدادات التطبيق.", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "الصلاحية مفعّلة تلقائياً في إصدار الأندرويد لديك.", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnPermBattery.setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        binding.btnPermFullScreen.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    openAppNotificationSettings()
                }
            } else {
                Toast.makeText(this, "مفعّل تلقائياً على هذا الإصدار.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showTimePicker() {
        val h = AlarmPrefs.getHour(this)
        val m = AlarmPrefs.getMinute(this)
        TimePickerDialog(
            this,
            { _, selectedHour, selectedMinute ->
                AlarmPrefs.setTime(this, selectedHour, selectedMinute)
                refreshTimeUi()
            },
            h,
            m,
            true
        ).show()
    }

    private fun openAudioPicker(stage: AlarmStage) {
        pickingForStage = stage
        audioPickerLauncher.launch(arrayOf("audio/*"))
    }

    private fun triggerTest(stage: AlarmStage) {
        if (!ensureExactAlarmPermission()) return
        AlarmScheduler.scheduleTestAlarm(this, stage, 3000L)
        Toast.makeText(
            this,
            "سيبدأ اختبار المرحلة ${stage.number} بعد 3 ثوانٍ — أقفل الشاشة الآن للتجربة!",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun ensureExactAlarmPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                Toast.makeText(
                    this,
                    "يرجى تفعيل صلاحية «المنبهات الدقيقة» أولاً من زر الصلاحيات بالأسفل.",
                    Toast.LENGTH_LONG
                ).show()
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                }
                return false
            }
        }
        return true
    }

    private fun openAppNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshAllUi() {
        refreshTimeUi()
        refreshIntervalsUi()
        refreshSoundsUi()
        refreshStatusUi()
        refreshPermissionsUi()
    }

    private fun refreshTimeUi() {
        binding.tvSelectedTime.text = String.format(
            Locale.US,
            "%02d:%02d",
            AlarmPrefs.getHour(this),
            AlarmPrefs.getMinute(this)
        )
    }

    private fun refreshIntervalsUi() {
        binding.tvEscalationMin.text = "${AlarmPrefs.getEscalationMinutes(this)} د"
        binding.tvSnoozeMin.text = "${AlarmPrefs.getSnoozeMinutes(this)} د"
    }

    private fun refreshSoundsUi() {
        val s1 = AlarmPrefs.getSoundName(this, AlarmStage.STAGE_1)
        val s2 = AlarmPrefs.getSoundName(this, AlarmStage.STAGE_2)
        val s3 = AlarmPrefs.getSoundName(this, AlarmStage.STAGE_3)
        binding.tvSound1Name.text = if (s1 != null) "مخصص: $s1" else "الصوت الافتراضي: نغمة جرس هادئة مدمجة"
        binding.tvSound2Name.text = if (s2 != null) "مخصص: $s2" else "الصوت الافتراضي: رنين مزدوج قوي مدمج"
        binding.tvSound3Name.text = if (s3 != null) "مخصص: $s3" else "الصوت الافتراضي: صفارة إنذار حادة مدمجة"
    }

    private fun refreshStatusUi() {
        val active = AlarmPrefs.isActive(this)
        if (!active) {
            binding.statusDot.setBackgroundResource(R.drawable.bg_status_dot_off)
            binding.tvStatusTitle.text = "لا يوجد منبه مفعّل حالياً"
            binding.tvStatusDetail.text = "اضبط الوقت ثم اضغط «تفعيل المنبه الذكي»."
            binding.btnCancelActive.visibility = View.GONE
            return
        }

        binding.statusDot.setBackgroundResource(R.drawable.bg_status_dot_on)
        binding.btnCancelActive.visibility = View.VISIBLE

        val fmt = SimpleDateFormat("HH:mm", Locale.US)
        val nextTimeStr = fmt.format(Date(AlarmPrefs.getScheduledAt(this)))
        val stage = AlarmPrefs.getPendingStage(this)
        val inSafety = AlarmPrefs.isInSafetyNet(this)

        if (inSafety) {
            binding.tvStatusTitle.text = "وضع الأمان نشط — المرحلة ${stage.number} قادمة"
            binding.tvStatusDetail.text = "سيعاود الرنين الساعة $nextTimeStr (إذا كنت مستيقظاً تماماً يمكنك إلغاؤه الآن)."
        } else {
            binding.tvStatusTitle.text = "المنبه مفعّل للساعة $nextTimeStr"
            binding.tvStatusDetail.text = "التنبيه الأول (المرحلة 1): صوت فقط بدون اهتزاز — ثم تصعيد تلقائي عند عدم الإنهاء الخالص."
        }
    }

    private fun refreshPermissionsUi() {
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true

        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else true

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        val fullScreenOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent()
        } else true

        val ok = "مفعّل"
        val off = "يحتاج تفعيل"
        binding.tvPermSummary.text = buildString {
            append("• الإشعارات: ${if (notifOk) ok else off}
")
            append("• المنبه الدقيق: ${if (exactOk) ok else off}
")
            append("• استثناء البطارية: ${if (batteryOk) ok else off}
")
            append("• ملء الشاشة فوق القفل: ${if (fullScreenOk) ok else off}")
        }
    }
}
