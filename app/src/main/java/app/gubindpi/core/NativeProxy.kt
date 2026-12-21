package app.gubindpi.core

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import app.gubindpi.services.TgProxyService

object NativeProxy {
    private const val TAG = "GubinTelegram"
    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) { appContext = context.applicationContext }

    @JvmStatic external fun nativeStart(args: String): String?
    @JvmStatic external fun nativeStop()
    @JvmStatic external fun nativeIsRunning(): Boolean

    @JvmStatic fun onNativeLog(message: String) { Log.i(TAG, message) }

    @JvmStatic fun onNativeListening(link: String) {
        Log.i(TAG, "Telegram WS proxy listening")
        val context = appContext ?: return
        val preferences = context.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE)
        if (!preferences.getBoolean("gubin_tg_proxy_enabled", false)) {
            // A stop can arrive while the Rust listener is finishing its bind.
            nativeStop()
            return
        }
        preferences.edit {
            putString("link", link)
            putBoolean("running", true)
        }
        context.sendBroadcast(Intent(TgProxyService.ACTION_STATUS).setPackage(context.packageName)
            .putExtra("running", true).putExtra("link", link))
    }

    @JvmStatic fun onNativeError(message: String) {
        Log.e(TAG, message)
        val context = appContext ?: return
        val preferences = context.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE)
        val enabled = preferences.getBoolean("gubin_tg_proxy_enabled", false)
        preferences.edit {
            putBoolean("running", false)
            remove("link")
            if (enabled) putString("error", message) else remove("error")
        }
        val status = Intent(TgProxyService.ACTION_STATUS).setPackage(context.packageName)
            .putExtra("running", false)
        if (enabled) status.putExtra("error", message)
        context.sendBroadcast(status)
        context.stopService(Intent(context, TgProxyService::class.java))
    }

    @JvmStatic fun onNativeStopped() {
        val context = appContext ?: return
        context.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE).edit {
            putBoolean("running", false)
            remove("link")
        }
        context.sendBroadcast(Intent(TgProxyService.ACTION_STATUS).setPackage(context.packageName)
            .putExtra("running", false))
    }
}
