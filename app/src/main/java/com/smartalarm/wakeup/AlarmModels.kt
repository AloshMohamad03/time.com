package com.smartalarm.wakeup

import android.content.Context

enum class AlarmStage(val number: Int) {
    STAGE_1(1),
    STAGE_2(2),
    STAGE_3(3);

    fun nextStage(): AlarmStage = when (this) {
        STAGE_1 -> STAGE_2
        STAGE_2 -> STAGE_3
        STAGE_3 -> STAGE_3
    }

    companion object {
        fun fromNumber(num: Int): AlarmStage = when (num) {
            2 -> STAGE_2
            3 -> STAGE_3
            else -> STAGE_1
        }
    }
}

object AlarmPrefs {
    private const val PREF_NAME = "smart_alarm_prefs"

    private const val KEY_HOUR = "alarm_hour"
    private const val KEY_MINUTE = "alarm_minute"
    private const val KEY_LABEL = "alarm_label"
    private const val KEY_ESC_MIN = "escalation_minutes"
    private const val KEY_SNOOZE_MIN = "snooze_minutes"
    private const val KEY_BOOST_VOL = "boost_volume"

    private const val KEY_SOUND_URI_PREFIX = "sound_uri_"
    private const val KEY_SOUND_NAME_PREFIX = "sound_name_"

    private const val KEY_ACTIVE = "alarm_active"
    private const val KEY_SCHEDULED_AT = "scheduled_at_ms"
    private const val KEY_PENDING_STAGE = "pending_stage"
    private const val KEY_IN_SAFETY_NET = "in_safety_net"
    private const val KEY_PREV_VOLUME = "prev_alarm_volume"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getHour(ctx: Context): Int = prefs(ctx).getInt(KEY_HOUR, 7)
    fun getMinute(ctx: Context): Int = prefs(ctx).getInt(KEY_MINUTE, 0)
    fun setTime(ctx: Context, hour: Int, minute: Int) {
        prefs(ctx).edit().putInt(KEY_HOUR, hour).putInt(KEY_MINUTE, minute).apply()
    }

    fun getLabel(ctx: Context): String = prefs(ctx).getString(KEY_LABEL, "") ?: ""
    fun setLabel(ctx: Context, label: String) {
        prefs(ctx).edit().putString(KEY_LABEL, label.trim()).apply()
    }

    fun getEscalationMinutes(ctx: Context): Int = prefs(ctx).getInt(KEY_ESC_MIN, 10)
    fun setEscalationMinutes(ctx: Context, minutes: Int) {
        prefs(ctx).edit().putInt(KEY_ESC_MIN, minutes.coerceIn(1, 30)).apply()
    }

    fun getSnoozeMinutes(ctx: Context): Int = prefs(ctx).getInt(KEY_SNOOZE_MIN, 5)
    fun setSnoozeMinutes(ctx: Context, minutes: Int) {
        prefs(ctx).edit().putInt(KEY_SNOOZE_MIN, minutes.coerceIn(1, 15)).apply()
    }

    fun isBoostVolume(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BOOST_VOL, true)
    fun setBoostVolume(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BOOST_VOL, enabled).apply()
    }

    fun getSoundUri(ctx: Context, stage: AlarmStage): String? =
        prefs(ctx).getString("$KEY_SOUND_URI_PREFIX${stage.number}", null)

    fun getSoundName(ctx: Context, stage: AlarmStage): String? =
        prefs(ctx).getString("$KEY_SOUND_NAME_PREFIX${stage.number}", null)

    fun setSound(ctx: Context, stage: AlarmStage, uriString: String?, displayName: String?) {
        val editor = prefs(ctx).edit()
        if (uriString == null) {
            editor.remove("$KEY_SOUND_URI_PREFIX${stage.number}")
            editor.remove("$KEY_SOUND_NAME_PREFIX${stage.number}")
        } else {
            editor.putString("$KEY_SOUND_URI_PREFIX${stage.number}", uriString)
            editor.putString("$KEY_SOUND_NAME_PREFIX${stage.number}", displayName ?: "ملف صوتي مخصص")
        }
        editor.apply()
    }

    fun isActive(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ACTIVE, false)
    fun getScheduledAt(ctx: Context): Long = prefs(ctx).getLong(KEY_SCHEDULED_AT, 0L)
    fun getPendingStage(ctx: Context): AlarmStage =
        AlarmStage.fromNumber(prefs(ctx).getInt(KEY_PENDING_STAGE, 1))
    fun isInSafetyNet(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_IN_SAFETY_NET, false)

    fun setScheduledState(
        ctx: Context,
        active: Boolean,
        triggerAtMs: Long,
        stage: AlarmStage,
        inSafetyNet: Boolean
    ) {
        prefs(ctx).edit()
            .putBoolean(KEY_ACTIVE, active)
            .putLong(KEY_SCHEDULED_AT, triggerAtMs)
            .putInt(KEY_PENDING_STAGE, stage.number)
            .putBoolean(KEY_IN_SAFETY_NET, inSafetyNet)
            .apply()
    }

    fun clearActiveState(ctx: Context) {
        prefs(ctx).edit()
            .putBoolean(KEY_ACTIVE, false)
            .putLong(KEY_SCHEDULED_AT, 0L)
            .putInt(KEY_PENDING_STAGE, 1)
            .putBoolean(KEY_IN_SAFETY_NET, false)
            .apply()
    }

    fun savePrevAlarmVolume(ctx: Context, volume: Int) {
        if (prefs(ctx).getInt(KEY_PREV_VOLUME, -1) == -1) {
            prefs(ctx).edit().putInt(KEY_PREV_VOLUME, volume).apply()
        }
    }

    fun consumePrevAlarmVolume(ctx: Context): Int {
        val v = prefs(ctx).getInt(KEY_PREV_VOLUME, -1)
        prefs(ctx).edit().remove(KEY_PREV_VOLUME).apply()
        return v
    }
}
