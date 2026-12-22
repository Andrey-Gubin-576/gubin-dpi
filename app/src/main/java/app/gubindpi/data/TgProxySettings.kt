package app.gubindpi.data

import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.SecureRandom

object TgProxySettings {
    const val PREFS_NAME = "gubin_tg_proxy"
    const val KEY_ENABLED = "gubin_tg_proxy_enabled"
    const val KEY_PORT = "tg_listener_port"
    const val KEY_POOL_SIZE = "tg_pool_size"
    const val KEY_CLOUDFLARE = "tg_cloudflare_enabled"
    const val KEY_CLOUDFLARE_DOMAIN = "tg_cloudflare_domain"
    const val KEY_DC2 = "tg_dc2_ip"
    const val KEY_DC4 = "tg_dc4_ip"
    const val KEY_SECRET = "tg_secret"
    const val KEY_AUTOSTART = "tg_autostart"

    const val DEFAULT_PORT = 1444
    const val DEFAULT_POOL_SIZE = 4
    const val DEFAULT_DC2_IP = "149.154.167.220"
    const val DEFAULT_DC4_IP = "149.154.167.220"
    val POOL_SIZES = listOf(2, 4, 6)

    fun port(preferences: SharedPreferences): Int =
        preferences.getInt(KEY_PORT, DEFAULT_PORT).coerceIn(1, 65535)

    fun secret(preferences: SharedPreferences): String {
        val saved = preferences.getString(KEY_SECRET, null)
        if (saved != null && saved.matches(Regex("[0-9a-fA-F]{32}"))) return saved.lowercase()
        return generateSecret().also { preferences.edit { putString(KEY_SECRET, it) } }
    }

    fun generateSecret(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun buildArgs(preferences: SharedPreferences): String {
        val port = port(preferences)
        val poolSize = preferences.getInt(KEY_POOL_SIZE, DEFAULT_POOL_SIZE)
            .takeIf { it in POOL_SIZES } ?: DEFAULT_POOL_SIZE
        val secret = secret(preferences)
        val dc2 = preferences.getString(KEY_DC2, DEFAULT_DC2_IP).orEmpty().ifBlank { DEFAULT_DC2_IP }
        val dc4 = preferences.getString(KEY_DC4, DEFAULT_DC4_IP).orEmpty().ifBlank { DEFAULT_DC4_IP }
        val cloudflareEnabled = preferences.getBoolean(KEY_CLOUDFLARE, true)
        val customDomain = preferences.getString(KEY_CLOUDFLARE_DOMAIN, "").orEmpty().trim()

        val args = mutableListOf(
            "--host", "127.0.0.1",
            "--port", port.toString(),
            "--link-ip", "127.0.0.1",
            "--secret", secret,
            "--pool-size", poolSize.toString(),
            "--dc-ip", "2:$dc2",
            "--dc-ip", "4:$dc4",
        )
        if (cloudflareEnabled) {
            if (customDomain.isNotEmpty()) {
                args += listOf("--cf-domain", customDomain)
            } else {
                args += "--default-domains"
            }
        }
        return args.joinToString(" ")
    }
}
