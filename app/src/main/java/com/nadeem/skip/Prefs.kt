package com.nadeem.skip

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val FILE = "skip_prefs"
    const val SKIP_ENABLED = "skip_enabled"
    const val SKIP_COUNT = "skip_count"
    const val COUNTDOWN_SECONDS = "countdown_seconds"
    const val KEYWORD_ONLY = "keyword_only"
    const val TIMER_MINUTES = "timer_minutes"
    const val TIMER_END_AT = "timer_end_at"
    const val SEEN_SETUP = "seen_setup"

    fun of(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun skipEnabled(ctx: Context) = of(ctx).getBoolean(SKIP_ENABLED, false)
    fun setSkipEnabled(ctx: Context, on: Boolean) =
        of(ctx).edit().putBoolean(SKIP_ENABLED, on).apply()

    fun skipCount(ctx: Context) = of(ctx).getInt(SKIP_COUNT, 0)
    fun bumpSkipCount(ctx: Context): Int {
        val next = skipCount(ctx) + 1
        of(ctx).edit().putInt(SKIP_COUNT, next).apply()
        return next
    }
    fun resetSkipCount(ctx: Context) = of(ctx).edit().putInt(SKIP_COUNT, 0).apply()

    fun countdownSeconds(ctx: Context) = of(ctx).getInt(COUNTDOWN_SECONDS, 15)
    fun setCountdownSeconds(ctx: Context, seconds: Int) =
        of(ctx).edit().putInt(COUNTDOWN_SECONDS, seconds).apply()

    fun keywordOnly(ctx: Context) = of(ctx).getBoolean(KEYWORD_ONLY, false)
    fun setKeywordOnly(ctx: Context, on: Boolean) =
        of(ctx).edit().putBoolean(KEYWORD_ONLY, on).apply()

    fun timerMinutes(ctx: Context) = of(ctx).getInt(TIMER_MINUTES, 30)
    fun setTimerMinutes(ctx: Context, minutes: Int) =
        of(ctx).edit().putInt(TIMER_MINUTES, minutes).apply()

    fun timerEndAt(ctx: Context) = of(ctx).getLong(TIMER_END_AT, 0L)
    fun setTimerEndAt(ctx: Context, endAt: Long) =
        of(ctx).edit().putLong(TIMER_END_AT, endAt).apply()

    fun timerRunning(ctx: Context) = timerEndAt(ctx) > System.currentTimeMillis()
}
