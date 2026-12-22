package app.gubindpi.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.MenuItem
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.content.edit
import app.gubindpi.R
import app.gubindpi.data.TgProxySettings
import app.gubindpi.services.TgProxyService
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText

class TgProxySettingsActivity : BaseActivity() {
    private lateinit var portInput: TextInputEditText
    private lateinit var poolSizeSpinner: android.widget.Spinner
    private lateinit var cloudflareSwitch: MaterialSwitch
    private lateinit var cloudflareDomainInput: TextInputEditText
    private lateinit var dc2Input: TextInputEditText
    private lateinit var dc4Input: TextInputEditText
    private lateinit var secretInput: TextInputEditText
    private lateinit var autostartSwitch: MaterialSwitch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tg_proxy_settings)
        setupToolbar()
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val prefs = getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE)
        portInput = findViewById(R.id.tg_settings_port)
        poolSizeSpinner = findViewById(R.id.tg_settings_pool_size)
        cloudflareSwitch = findViewById(R.id.tg_settings_cloudflare)
        cloudflareDomainInput = findViewById(R.id.tg_settings_cf_domain)
        dc2Input = findViewById(R.id.tg_settings_dc2)
        dc4Input = findViewById(R.id.tg_settings_dc4)
        secretInput = findViewById(R.id.tg_settings_secret_value)
        autostartSwitch = findViewById(R.id.tg_settings_autostart)

        portInput.setText(TgProxySettings.port(prefs).toString())
        val poolOptions = TgProxySettings.POOL_SIZES
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, poolOptions.map { it.toString() })
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        poolSizeSpinner.adapter = adapter
        val savedPoolSize = prefs.getInt(TgProxySettings.KEY_POOL_SIZE, TgProxySettings.DEFAULT_POOL_SIZE)
        poolSizeSpinner.setSelection(poolOptions.indexOf(savedPoolSize).takeIf { it >= 0 } ?: 1)

        cloudflareSwitch.isChecked = prefs.getBoolean(TgProxySettings.KEY_CLOUDFLARE, true)
        cloudflareDomainInput.setText(prefs.getString(TgProxySettings.KEY_CLOUDFLARE_DOMAIN, "").orEmpty())
        dc2Input.setText(prefs.getString(TgProxySettings.KEY_DC2, TgProxySettings.DEFAULT_DC2_IP))
        dc4Input.setText(prefs.getString(TgProxySettings.KEY_DC4, TgProxySettings.DEFAULT_DC4_IP))
        val savedSecret = prefs.getString(TgProxySettings.KEY_SECRET, null)
        secretInput.setText(savedSecret?.takeIf { it.matches(Regex("[0-9a-fA-F]{32}")) }
            ?: TgProxySettings.generateSecret())
        autostartSwitch.isChecked = prefs.getBoolean(TgProxySettings.KEY_AUTOSTART, true)

        findViewById<android.view.View>(R.id.tg_settings_new_secret).setOnClickListener {
            secretInput.setText(TgProxySettings.generateSecret())
        }
        findViewById<android.view.View>(R.id.tg_settings_copy_secret).setOnClickListener {
            val secret = secretInput.text?.toString().orEmpty()
            if (secret.isNotBlank()) {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Telegram WS proxy secret", secret))
                Toast.makeText(this, R.string.tg_settings_secret_copied, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<android.view.View>(R.id.tg_settings_save).setOnClickListener { saveSettings() }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun saveSettings() {
        val port = portInput.text?.toString()?.toIntOrNull()
        if (port == null || port !in 1..65535) {
            portInput.error = getString(R.string.tg_settings_invalid_port)
            return
        }

        val dc2 = dc2Input.text?.toString()?.trim().orEmpty()
        val dc4 = dc4Input.text?.toString()?.trim().orEmpty()
        if (!isValidIpv4(dc2)) {
            dc2Input.error = getString(R.string.tg_settings_invalid_ip)
            return
        }
        if (!isValidIpv4(dc4)) {
            dc4Input.error = getString(R.string.tg_settings_invalid_ip)
            return
        }

        val customDomain = cloudflareDomainInput.text?.toString()?.trim().orEmpty()
        if (cloudflareSwitch.isChecked && customDomain.isNotEmpty() && !isValidDomain(customDomain)) {
            cloudflareDomainInput.error = getString(R.string.tg_settings_invalid_domain)
            return
        }

        val secret = secretInput.text?.toString()?.trim()?.lowercase().orEmpty()
        if (!secret.matches(Regex("[0-9a-f]{32}"))) {
            secretInput.error = getString(R.string.tg_settings_secret_value)
            return
        }

        val prefs = getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE)
        val oldSecret = prefs.getString(TgProxySettings.KEY_SECRET, null)
        val restartNeeded = port != TgProxySettings.port(prefs) ||
            poolSizeSpinner.selectedItem.toString().toInt() != prefs.getInt(
                TgProxySettings.KEY_POOL_SIZE, TgProxySettings.DEFAULT_POOL_SIZE
            ) || cloudflareSwitch.isChecked != prefs.getBoolean(TgProxySettings.KEY_CLOUDFLARE, true) ||
            customDomain != prefs.getString(TgProxySettings.KEY_CLOUDFLARE_DOMAIN, "").orEmpty() ||
            dc2 != prefs.getString(TgProxySettings.KEY_DC2, TgProxySettings.DEFAULT_DC2_IP) ||
            dc4 != prefs.getString(TgProxySettings.KEY_DC4, TgProxySettings.DEFAULT_DC4_IP) ||
            secret != oldSecret

        prefs.edit {
            putInt(TgProxySettings.KEY_PORT, port)
            putInt(TgProxySettings.KEY_POOL_SIZE, poolSizeSpinner.selectedItem.toString().toInt())
            putBoolean(TgProxySettings.KEY_CLOUDFLARE, cloudflareSwitch.isChecked)
            putString(TgProxySettings.KEY_CLOUDFLARE_DOMAIN, customDomain)
            putString(TgProxySettings.KEY_DC2, dc2)
            putString(TgProxySettings.KEY_DC4, dc4)
            putString(TgProxySettings.KEY_SECRET, secret)
            putBoolean(TgProxySettings.KEY_AUTOSTART, autostartSwitch.isChecked)
        }

        val enabled = prefs.getBoolean(TgProxySettings.KEY_ENABLED, false)
        if (enabled && restartNeeded) TgProxyService.restart(this)
        Toast.makeText(this, R.string.tg_settings_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part ->
            val octet = part.toIntOrNull()
            part.isNotEmpty() && part.all(Char::isDigit) && octet != null && octet in 0..255
        }
    }

    private fun isValidDomain(value: String): Boolean {
        if (value.length !in 1..253 || value.startsWith('.') || value.endsWith('.')) return false
        return value.split('.').all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
                label.all { it.isLetterOrDigit() || it == '-' }
        }
    }
}
