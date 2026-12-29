package com.nadeem.skip

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.nadeem.skip.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val handler = Handler(Looper.getMainLooper())
    private var selectedMinutes = 30
    private var bindingSwitch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        selectedMinutes = Prefs.timerMinutes(this)
        buildChips()
        wireSwitch()
        wireButtons()

        if (!Prefs.of(this).getBoolean(Prefs.SEEN_SETUP, false)) {
            Prefs.of(this).edit().putBoolean(Prefs.SEEN_SETUP, true).apply()
            startActivity(Intent(this, SetupActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        handler.removeCallbacksAndMessages(null)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
    }

    private val ticker = object : Runnable {
        override fun run() {
            updateTimerUi()
            handler.postDelayed(this, 1000)
        }
    }

    // ---------- الواجهة ----------

    private fun buildChips() {
        val presets = mapOf(
            b.chip15 to 15, b.chip30 to 30, b.chip45 to 45, b.chip60 to 60
        )
        presets.forEach { (chip, minutes) ->
            chip.isChecked = minutes == selectedMinutes
            chip.setOnClickListener {
                selectedMinutes = minutes
                Prefs.setTimerMinutes(this, minutes)
                b.chipCustom.isChecked = false
            }
        }
        b.chipCustom.isChecked = selectedMinutes !in listOf(15, 30, 45, 60)
        b.chipCustom.setOnClickListener { askCustomMinutes() }
        if (!b.chip15.isChecked && !b.chip30.isChecked && !b.chip45.isChecked &&
            !b.chip60.isChecked && !b.chipCustom.isChecked
        ) {
            b.chip30.isChecked = true
        }
    }

    private fun askCustomMinutes() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "بالدقايق"
            setText(selectedMinutes.toString())
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("مدة مخصصة")
            .setView(input)
            .setPositiveButton("تمام") { _, _ ->
                val minutes = toEnglishDigits(input.text.toString()).toIntOrNull() ?: 0
                if (minutes in 1..720) {
                    selectedMinutes = minutes
                    Prefs.setTimerMinutes(this, minutes)
                    b.chip15.isChecked = false
                    b.chip30.isChecked = false
                    b.chip45.isChecked = false
                    b.chip60.isChecked = false
                    b.chipCustom.isChecked = true
                    b.chipCustom.text = "$minutes دقيقة"
                }
            }
            .setNegativeButton("إلغاء") { _, _ ->
                if (selectedMinutes in listOf(15, 30, 45, 60)) {
                    b.chipCustom.isChecked = false
                }
            }
            .show()
    }

    private fun wireSwitch() {
        b.switchSkip.setOnCheckedChangeListener { _, checked ->
            if (bindingSwitch) return@setOnCheckedChangeListener
            if (checked && !isAccessibilityEnabled()) {
                b.switchSkip.isChecked = false
                MaterialAlertDialogBuilder(this)
                    .setTitle("محتاج إذن سهولة الوصول")
                    .setMessage("عشان سكيب يدوس تخطي بدالك، لازم تفعّل إذن سهولة الوصول مرة واحدة بس.")
                    .setPositiveButton("افتح الإعدادات") { _, _ ->
                        startActivity(Intent(this, SetupActivity::class.java))
                    }
                    .setNegativeButton("بعدين", null)
                    .show()
            } else {
                Prefs.setSkipEnabled(this, checked)
                refresh()
            }
        }
    }

    private fun wireButtons() {
        b.btnTimer.setOnClickListener {
            if (Prefs.timerRunning(this)) {
                SleepTimerService.cancel(this)
                Prefs.setTimerEndAt(this, 0L)
            } else {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("محتاج إذن المايك")
                        .setMessage("المؤقت بيسألك «لسه صاحي؟» بالمايك قبل ما يقفل الشاشة. من غير الإذن هيقفل على طول.")
                        .setPositiveButton("افتح الإعدادات") { _, _ ->
                            startActivity(Intent(this, SetupActivity::class.java))
                        }
                        .setNegativeButton("شغّل من غير مايك") { _, _ ->
                            SleepTimerService.start(this, selectedMinutes)
                        }
                        .show()
                } else {
                    SleepTimerService.start(this, selectedMinutes)
                }
            }
            refresh()
        }
        b.btnSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        b.tvSetupLink.setOnClickListener { startActivity(Intent(this, SetupActivity::class.java)) }
    }

    private fun refresh() {
        val accessibility = isAccessibilityEnabled()
        bindingSwitch = true
        b.switchSkip.isChecked = accessibility && Prefs.skipEnabled(this)
        bindingSwitch = false
        b.tvSkipStatus.text = when {
            !accessibility -> getString(R.string.skip_off_perm)
            Prefs.skipEnabled(this) -> getString(R.string.skip_on)
            else -> getString(R.string.skip_off)
        }
        b.tvSkipCount.text = getString(R.string.skip_count, Prefs.skipCount(this))
        updateTimerUi()
    }

    private fun updateTimerUi() {
        val endAt = Prefs.timerEndAt(this)
        val left = endAt - System.currentTimeMillis()
        if (left > 0) {
            b.tvTimerState.visibility = android.view.View.VISIBLE
            b.tvTimerState.text = getString(R.string.remaining, formatLeft(left))
            b.btnTimer.text = getString(R.string.stop)
        } else {
            b.tvTimerState.visibility = android.view.View.GONE
            b.btnTimer.text = getString(R.string.start)
        }
    }

    private fun formatLeft(millis: Long): String {
        val total = (millis / 1000).toInt().coerceAtLeast(0)
        val m = total / 60
        val s = total % 60
        return String.format("%02d:%02d", m, s)
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = "$packageName/${SkipAccessibilityService::class.java.name}"
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun toEnglishDigits(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            sb.append(
                when (ch) {
                    in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
                    in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
                    else -> ch
                }
            )
        }
        return sb.toString().trim()
    }
}
