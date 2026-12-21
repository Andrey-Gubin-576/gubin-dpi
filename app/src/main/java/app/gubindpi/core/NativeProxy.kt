package app.gubindpi.core

import android.content.Context
import android.content.Intent
import android.util.Log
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
        val ctx = appContext ?: return
        ctx.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE).edit()
            .putString("link", link).putBoolean("running", true).apply()
        ctx.sendBroadcast(Intent(TgProxyService.ACTION_STATUS).setPackage(ctx.packageName)
            .putExtra("running", true).putExtra("link", link))
    }
    @JvmStatic fun onNativeError(message: String) {
        Log.e(TAG, message)
        val ctx = appContext ?: return
        ctx.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE).edit()
            .putBoolean("running", false).putString("error", message).apply()
        ctx.sendBroadcast(Intent(TgProxyService.ACTION_STATUS).setPackage(ctx.packageName)
            .putExtra("running", false).putExtra("error", message))
    }
    @JvmStatic fun onNativeStopped() {
        val ctx = appContext ?: return
        ctx.getSharedPreferences("gubin_tg_proxy", Context.MODE_PRIVATE).edit()
            .putBoolean("running", false).apply()
        ctx.sendBroadcast(Intent(TgProxyService.ACTION_STATUS).setPackage(ctx.packageName)
            .putExtra("running", false))
    }
}
