package com.nadeem.skip

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import com.nadeem.skip.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)

        val current = Prefs.countdownSeconds(this)
        val chips = mapOf(b.cd10 to 10, b.cd15 to 15, b.cd20 to 20, b.cd30 to 30)
        chips.forEach { (chip, seconds) ->
            chip.isChecked = seconds == current
            chip.setOnClickListener { Prefs.setCountdownSeconds(this, seconds) }
        }
        if (chips.keys.none { it.isChecked }) b.cd15.isChecked = true

        b.switchKeyword.isChecked = Prefs.keywordOnly(this)
        b.switchKeyword.setOnCheckedChangeListener { _, checked ->
            Prefs.setKeywordOnly(this, checked)
        }

        b.btnOpenSetup.setOnClickListener { startActivity(Intent(this, SetupActivity::class.java)) }
        b.btnResetCount.setOnClickListener {
            Prefs.resetSkipCount(this)
            refreshPerms()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPerms()
    }

    private fun refreshPerms() {
        val accessibility = isAccessibilityEnabled()
        val overlay = Settings.canDrawOverlays(this)
        b.tvPerms.text = buildString {
            append(if (accessibility) "✅ سهولة الوصول" else "⬜ سهولة الوصول")
            append(" · ")
            append(if (overlay) "✅ البانر فوق التطبيقات" else "⬜ البانر فوق التطبيقات")
            append("\n")
            append("عداد الإعلانات: ${Prefs.skipCount(this@SettingsActivity)}")
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = "$packageName/${SkipAccessibilityService::class.java.name}"
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }
}
