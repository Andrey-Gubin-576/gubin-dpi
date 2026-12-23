package app.gubindpi.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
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

            // BOOT_COMPLETED can arrive long after elapsedRealtime reaches five minutes,
            // especially when the user unlocks the device later. Android already suppresses
            // this broadcast for force-stopped packages; honor the user's explicit autostart flags.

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
