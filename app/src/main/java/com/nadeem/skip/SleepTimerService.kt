package com.nadeem.skip

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

/**
 * مؤقت النوم: لما الوقت يخلص بيظهر بانر من غير صوت فيه عد تنازلي،
 * بيفتح المايك. أي كلام = الفيديو يكمل والمؤقت يرجع من الأول.
 * مفيش كلام = يوقف التشغيل ويقفل الشاشة.
 */
class SleepTimerService : Service() {

    companion object {
        const val ACTION_START = "com.nadeem.skip.START_TIMER"
        const val ACTION_CANCEL = "com.nadeem.skip.CANCEL_TIMER"
        const val EXTRA_MINUTES = "minutes"

        private const val CHANNEL_ID = "sleep_timer"
        private const val NOTIF_ID = 4101

        fun start(ctx: Context, minutes: Int) {
            val intent = Intent(ctx, SleepTimerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MINUTES, minutes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(intent)
            else ctx.startService(intent)
        }

        fun cancel(ctx: Context) {
            ctx.startService(Intent(ctx, SleepTimerService::class.java).apply { action = ACTION_CANCEL })
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }

    private var minutes = 30
    private var endAt = 0L
    private var overlay: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var countdownLeft = 0
    private var voice: VoiceWatcher? = null
    private var phase = Phase.WAITING

    private enum class Phase { WAITING, ASKING, FINISHED }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForegroundSafely(buildNotification(getString(R.string.timer_title)))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelEverything()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                minutes = intent.getIntExtra(EXTRA_MINUTES, Prefs.timerMinutes(this))
                Prefs.setTimerMinutes(this, minutes)
                beginWaiting()
            }
            else -> {
                // الخدمة رجعت من غير أمر: لو مفيش مؤقت شغال نقفلها
                if (phase == Phase.WAITING && endAt == 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    // ---------- المرحلة ١: المؤقت ----------

    private fun beginWaiting() {
        phase = Phase.WAITING
        endAt = System.currentTimeMillis() + minutes * 60_000L
        Prefs.setTimerEndAt(this, endAt)
        updateNotification()
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ onTimerFinished() }, minutes * 60_000L)
    }

    private fun onTimerFinished() {
        if (phase != Phase.WAITING) return
        phase = Phase.ASKING
        countdownLeft = Prefs.countdownSeconds(this)
        showOverlay()
        startListening()
        main.postDelayed(tick, 1000)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (phase != Phase.ASKING) return
            countdownLeft -= 1
            updateOverlayText()
            if (countdownLeft <= 0) {
                shutDown()
            } else {
                main.postDelayed(this, 1000)
            }
        }
    }

    private fun startListening() {
        val watcher = VoiceWatcher(this, Prefs.keywordOnly(this)) { said ->
            onUserSpoke(said)
        }
        watcher.onUnavailable = {
            // لو التعرّف على الكلام مش متاح، البانر بيفضل والزرار شغال
        }
        voice = watcher
        watcher.start()
    }

    private fun onUserSpoke(said: String) {
        if (phase != Phase.ASKING) return
        phase = Phase.FINISHED
        main.removeCallbacksAndMessages(null)
        voice?.stop()
        voice = null
        updateOverlayText(said)
        main.postDelayed({ hideOverlay() }, 1600)
        // المؤقت يرجع من الأول
        main.postDelayed({
            hideOverlay()
            beginWaiting()
        }, 1800)
    }

    // ---------- المرحلة ٢: القفل ----------

    private fun shutDown() {
        if (phase == Phase.FINISHED) return
        phase = Phase.FINISHED
        main.removeCallbacksAndMessages(null)
        voice?.stop()
        voice = null
        hideOverlay()
        Prefs.setTimerEndAt(this, 0L)
        pausePlayback()
        main.postDelayed({
            val locked = SkipAccessibilityService.lockScreen()
            if (!locked) notifyCantLock()
            stopSelf()
        }, 700)
    }

    /** media key pause مرتين — أضمن من مرة واحدة على يوتيوب. */
    private fun pausePlayback() {
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE)
            am.dispatchMediaKeyEvent(down)
            am.dispatchMediaKeyEvent(up)
            main.postDelayed({
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
            }, 250)
        } catch (_: Exception) {
        }
    }

    private fun notifyCantLock() {
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val text = if (km.isKeyguardLocked) "الشاشة مقفولة بالفعل" else "مقدرتش أقفل الشاشة — فعّل إذن سهولة الوصول"
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID + 1, n)
        } catch (_: Exception) {
        }
    }

    // ---------- البانر ----------

    private fun showOverlay() {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        if (overlay != null) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#EE12171F"))
                setStroke(dp(1), Color.parseColor("#3A4553"))
            }
        }

        val title = TextView(this).apply {
            text = "هقفل الشاشة بعد شوية"
            setTextColor(Color.parseColor("#F2F5F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val number = TextView(this).apply {
            id = View.generateViewId()
            tag = "number"
            text = countdownLeft.toString()
            setTextColor(Color.parseColor("#E0BE6A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 46f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(4))
        }
        val hint = TextView(this).apply {
            tag = "hint"
            text = "اتكلم لو لسه صاحي… أي كلمة وأسيب الفيديو"
            setTextColor(Color.parseColor("#9AA6B4"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        val button = TextView(this).apply {
            text = "لسه صاحي"
            setTextColor(Color.parseColor("#0E1116"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#2FA37A"))
            }
            setOnClickListener { onUserSpoke("زر") }
        }
        card.addView(title)
        card.addView(number)
        card.addView(hint)
        val btnRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        btnRow.addView(button)
        card.addView(btnRow)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        try {
            wm.addView(card, params)
            overlay = card
            overlayParams = params
        } catch (_: Exception) {
            overlay = null
        }
    }

    private fun updateOverlayText(said: String? = null) {
        val card = overlay ?: return
        val number = card.findViewWithTag<TextView>("number")
        val hint = card.findViewWithTag<TextView>("hint")
        if (said != null) {
            number?.text = "👍"
            hint?.text = "تمام، سايب الفيديو شغال… والمؤقت رجع من الأول"
        } else {
            number?.text = countdownLeft.toString()
        }
    }

    private fun hideOverlay() {
        val view = overlay ?: return
        try {
            wm.removeView(view)
        } catch (_: Exception) {
        }
        overlay = null
        overlayParams = null
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    // ---------- الإشعار ----------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL_ID, "مؤقت النوم", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, SleepTimerService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.timer_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    private fun updateNotification() {
        val left = ((endAt - System.currentTimeMillis()) / 60000).coerceAtLeast(0)
        val text = if (left > 0) "فاضل $left دقيقة" else "فاضل أقل من دقيقة"
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            startForeground(NOTIF_ID, notification)
        } catch (_: Throwable) {
            try {
                startForeground(NOTIF_ID, buildNotification(getString(R.string.timer_title)))
            } catch (_: Throwable) {
            }
        }
    }

    private fun cancelEverything() {
        main.removeCallbacksAndMessages(null)
        voice?.stop()
        voice = null
        hideOverlay()
        Prefs.setTimerEndAt(this, 0L)
        phase = Phase.FINISHED
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        voice?.stop()
        voice = null
        hideOverlay()
        super.onDestroy()
    }
}
