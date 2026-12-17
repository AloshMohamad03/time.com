package com.smartalarm.wakeup

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.smartalarm.wakeup.databinding.ActivityAlarmBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAlarmBinding
    private var stage: AlarmStage = AlarmStage.STAGE_1
    private var isTest: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private var flashState = false
    private var holdStartMs = 0L
    private var isHoldingFinal = false
    private val holdDurationMs = 2000L

    private var pulseAnimator: AnimatorSet? = null

    private val clockRunnable = object : Runnable {
        override fun run() {
            val fmt = SimpleDateFormat("HH:mm", Locale.US)
            binding.tvAlarmClock.text = fmt.format(Date())
            handler.postDelayed(this, 1000L)
        }
    }

    private val flashRunnable = object : Runnable {
        override fun run() {
            if (stage == AlarmStage.STAGE_3) {
                flashState = !flashState
                val bg = ContextCompat.getColor(
                    this@AlarmActivity,
                    if (flashState) R.color.stage3_flash else R.color.stage3_bg
                )
                binding.alarmRoot.setBackgroundColor(bg)
                handler.postDelayed(this, 360L)
            }
        }
    }

    private val holdProgressRunnable = object : Runnable {
        override fun run() {
            if (!isHoldingFinal) return
            val elapsed = System.currentTimeMillis() - holdStartMs
            val progress = ((elapsed * 100) / holdDurationMs).toInt().coerceIn(0, 100)
            binding.progressFinalHold.progress = progress
            if (elapsed >= holdDurationMs) {
                isHoldingFinal = false
                performFinalDismiss()
            } else {
                handler.postDelayed(this, 25L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockScreenDisplay()

        binding = ActivityAlarmBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val d = resources.displayMetrics.density
        val padH = (24 * d).toInt()
        val padTop = (24 * d).toInt()
        val padBot = (16 * d).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.alarmContent) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left + padH, bars.top + padTop, bars.right + padH, bars.bottom + padBot)
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                Toast.makeText(
                    this@AlarmActivity,
                    "استخدم زر غفوة أو إنهاء (أو اضغط مطولاً على إنهاء خالص)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })

        readIntent(intent)
        setupButtons()
        applyStageUi()
        handler.post(clockRunnable)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        applyStageUi()
    }

    private fun readIntent(i: Intent?) {
        val stageNum = i?.getIntExtra(AlarmScheduler.EXTRA_STAGE, 1) ?: 1
        stage = AlarmStage.fromNumber(stageNum)
        isTest = i?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false) ?: false
    }

    private fun enableLockScreenDisplay() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            km.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
    }

    private fun applyStageUi() {
        handler.removeCallbacks(flashRunnable)
        pulseAnimator?.cancel()

        val d = resources.displayMetrics.density
        val escMin = AlarmPrefs.getEscalationMinutes(this)
        val snoozeMin = AlarmPrefs.getSnoozeMinutes(this)
        val label = AlarmPrefs.getLabel(this)

        binding.tvAlarmLabelDisplay.text = when {
            isTest -> "تجربة المرحلة ${stage.number}"
            label.isNotEmpty() -> label
            else -> "حان وقت الاستيقاظ"
        }
        binding.btnSnooze.text = "غفوة ($snoozeMin دقائق)"

        val accentColor: Int
        val btnTextColor: Int
        val bgColor: Int
        val badgeText: String
        val stageMessage: String
        val dismissHint: String
        val pulseDuration: Long

        when (stage) {
            AlarmStage.STAGE_1 -> {
                accentColor = ContextCompat.getColor(this, R.color.stage1_accent)
                btnTextColor = Color.parseColor("#0A0B0E")
                bgColor = ContextCompat.getColor(this, R.color.stage1_bg)
                badgeText = "المرحلة 1 — صوت فقط بدون اهتزاز"
                stageMessage = "تنبيه أول هادئ وبلا أي اهتزاز.\nإذا ضغطت «إنهاء» الأساسية، يبقى وضع الأمان نشطاً ويعاود الرنين باهتزاز قوي بعد $escMin دقائق."
                dismissHint = "سيعيد الرنين بالمرحلة 2 باهتزاز قوي بعد $escMin دقائق"
                pulseDuration = 1600L
            }
            AlarmStage.STAGE_2 -> {
                accentColor = ContextCompat.getColor(this, R.color.stage2_accent)
                btnTextColor = Color.parseColor("#0A0B0E")
                bgColor = ContextCompat.getColor(this, R.color.stage2_bg)
                badgeText = "المرحلة 2 — اهتزاز قوي"
                stageMessage = "لقد مرّت مهلة الأمان ولم يتم الإنهاء الخالص!\nإذا ضغطت «إنهاء» الآن، سيرن بالمرحلة 3 (أقوى اهتزاز وصوت مزعج) بعد $escMin دقائق."
                dismissHint = "سيعيد الرنين بالمرحلة 3 (الإنذار الأقصى) بعد $escMin دقائق"
                pulseDuration = 850L
            }
            AlarmStage.STAGE_3 -> {
                accentColor = ContextCompat.getColor(this, R.color.stage3_accent)
                btnTextColor = Color.WHITE
                bgColor = ContextCompat.getColor(this, R.color.stage3_bg)
                badgeText = "المرحلة 3 — الإنذار الأقصى!"
                stageMessage = "المرحلة القصوى: اهتزاز مستمر وصوت إنذار حاد!\nلن يُلغى المنبه إلا بالضغط المطوّل على الزر الصغير «إنهاء خالص» بالأسفل."
                dismissHint = "الضغط هنا يؤجّل الإنذار الأقصى $snoozeMin دقائق فقط"
                pulseDuration = 420L
                handler.post(flashRunnable)
            }
        }

        binding.alarmRoot.setBackgroundColor(bgColor)
        binding.tvStageBadge.text = badgeText
        binding.tvStageBadge.setTextColor(accentColor)
        binding.tvStageMessage.text = stageMessage
        binding.tvBasicDismissHint.text = dismissHint

        binding.tvStageBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * d
            setColor((accentColor and 0x00FFFFFF) or 0x26000000)
            setStroke((1.5f * d).toInt(), accentColor)
        }

        binding.pulseRing.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((accentColor and 0x00FFFFFF) or 0x1A000000)
            setStroke((3f * d).toInt(), accentColor)
        }

        val btnShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 18f * d
            setColor(accentColor)
        }
        binding.btnBasicDismiss.background = RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#44FFFFFF")),
            btnShape,
            null
        )
        binding.btnBasicDismiss.setTextColor(btnTextColor)

        val sx = ObjectAnimator.ofFloat(binding.pulseRing, View.SCALE_X, 0.94f, 1.07f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = pulseDuration
        }
        val sy = ObjectAnimator.ofFloat(binding.pulseRing, View.SCALE_Y, 0.94f, 1.07f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = pulseDuration
        }
        pulseAnimator = AnimatorSet().apply {
            playTogether(sx, sy)
            start()
        }
    }

    private fun setupButtons() {
        binding.btnBasicDismiss.setOnClickListener {
            stopAlarmService()
            if (isTest) {
                Toast.makeText(
                    this,
                    "في الاستخدام الحقيقي سينتقل للمرحلة التالية بعد المهلة المحددة.",
                    Toast.LENGTH_LONG
                ).show()
                finish()
                return@setOnClickListener
            }

            val escMin = AlarmPrefs.getEscalationMinutes(this)
            val snoozeMin = AlarmPrefs.getSnoozeMinutes(this)

            if (stage == AlarmStage.STAGE_3) {
                val triggerAt = System.currentTimeMillis() + snoozeMin * 60_000L
                AlarmScheduler.scheduleAt(this, triggerAt, AlarmStage.STAGE_3, inSafetyNet = true)
                Toast.makeText(
                    this,
                    "الإنذار الأقصى مستمر: سيعاود الرنين بعد $snoozeMin دقائق حتى تضغط إنهاء خالص.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                val next = stage.nextStage()
                val triggerAt = System.currentTimeMillis() + escMin * 60_000L
                AlarmScheduler.scheduleAt(this, triggerAt, next, inSafetyNet = true)
                Toast.makeText(
                    this,
                    "وضع الأمان نشط: سيرن بالمرحلة ${next.number} بعد $escMin دقائق.",
                    Toast.LENGTH_LONG
                ).show()
            }
            finish()
        }

        binding.btnSnooze.setOnClickListener {
            stopAlarmService()
            if (isTest) {
                Toast.makeText(this, "انتهت تجربة الغفوة.", Toast.LENGTH_SHORT).show()
                finish()
                return@setOnClickListener
            }
            val snoozeMin = AlarmPrefs.getSnoozeMinutes(this)
            val triggerAt = System.currentTimeMillis() + snoozeMin * 60_000L
            AlarmScheduler.scheduleAt(
                this,
                triggerAt,
                stage,
                inSafetyNet = (stage != AlarmStage.STAGE_1)
            )
            Toast.makeText(this, "تمت الغفوة لمدة $snoozeMin دقائق.", Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnFinalDismiss.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isHoldingFinal = true
                    holdStartMs = System.currentTimeMillis()
                    binding.progressFinalHold.visibility = View.VISIBLE
                    binding.progressFinalHold.progress = 0
                    binding.btnFinalDismiss.text = "استمر بالضغط للتأكيد..."
                    handler.post(holdProgressRunnable)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isHoldingFinal) {
                        isHoldingFinal = false
                        handler.removeCallbacks(holdProgressRunnable)
                        binding.progressFinalHold.progress = 0
                        binding.progressFinalHold.visibility = View.INVISIBLE
                        binding.btnFinalDismiss.text = "إنهاء خالص (ضغط مطول)"
                        v.performClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun performFinalDismiss() {
        stopAlarmService()
        if (!isTest) {
            AlarmScheduler.cancelAll(this)
        }
        Toast.makeText(this, "صباح الخير! تم إنهاء المنبه نهائياً.", Toast.LENGTH_LONG).show()
        finish()
    }

    private fun stopAlarmService() {
        try {
            val stopIntent = Intent(this, AlarmForegroundService::class.java).apply {
                action = AlarmForegroundService.ACTION_STOP
            }
            startService(stopIntent)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pulseAnimator?.cancel()
        super.onDestroy()
    }
}
