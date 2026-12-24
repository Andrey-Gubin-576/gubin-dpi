package app.gubindpi.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import app.gubindpi.data.Mode
import app.gubindpi.data.START_ACTION
import app.gubindpi.services.ServiceManager
import app.gubindpi.services.TgProxyService
import app.gubindpi.utility.getPreferences
import app.gubindpi.utility.mode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_REBOOT ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON") {

            // Android 15 may redeliver BOOT_COMPLETED when the user brings a stopped app
            // back to life. Ignore same-boot duplicates, but still handle a genuinely new boot.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val bootCount = Settings.Global.getInt(
                    context.contentResolver, Settings.Global.BOOT_COUNT, -1,
                )
                if (bootCount >= 0) {
                    val prefs = context.getPreferences()
                    if (prefs.getInt("last_autostart_boot_count", -1) == bootCount) return
                    prefs.edit { putInt("last_autostart_boot_count", bootCount) }
                }
            }

            val tgPrefs = context.getSharedPreferences(app.gubindpi.data.TgProxySettings.PREFS_NAME, Context.MODE_PRIVATE)
            val tgEnabled = tgPrefs.getBoolean(
                app.gubindpi.data.TgProxySettings.KEY_ENABLED,
                tgPrefs.getBoolean("running", false),
            )
            if (tgEnabled && tgPrefs.getBoolean(app.gubindpi.data.TgProxySettings.KEY_AUTOSTART, true)) {
                try { TgProxyService.start(context.applicationContext) }
                catch (e: Exception) { Log.e(TAG, "Failed to start Telegram proxy after boot", e) }
            }

            val preferences = context.getPreferences()
            val autorunEnabled = preferences.getBoolean("autostart", false)

            if(autorunEnabled) {
                val mode = preferences.mode()
                if (mode == Mode.VPN && VpnService.prepare(context) != null) return
                val pending = goAsync()

                CoroutineScope(Dispatchers.Main.immediate).launch {
                    try {
                        ServiceManager.handleAction(context.applicationContext, START_ACTION, mode)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to start service after boot", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
