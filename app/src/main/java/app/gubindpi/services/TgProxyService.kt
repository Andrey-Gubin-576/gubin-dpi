package app.gubindpi.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import app.gubindpi.R
import app.gubindpi.activities.MainActivity
import app.gubindpi.core.NativeProxy

class TgProxyService : Service() {
    companion object {
        const val ACTION_START = "app.gubindpi.tg.START"
        const val ACTION_STOP = "app.gubindpi.tg.STOP"
        const val ACTION_STATUS = "app.gubindpi.tg.STATUS"
        private const val CHANNEL = "gubin_tg_proxy"
        private const val NOTIFICATION_ID = 1444

        fun start(context: Context) {
            val i = Intent(context, TgProxyService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }
        fun stop(context: Context) {
            context.startService(Intent(context, TgProxyService::class.java).setAction(ACTION_STOP))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NativeProxy.initialize(this)
        System.loadLibrary("tg_ws_proxy_jni")
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Telegram WS прокси", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                try { NativeProxy.nativeStop() } catch (e: Exception) { Log.w("GubinTelegram", "stop", e) }
                getSharedPreferences("gubin_tg_proxy", MODE_PRIVATE).edit().putBoolean("running", false).apply()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
            else -> {
                startForegroundCompat()
                if (!NativeProxy.nativeIsRunning()) {
                    val args = "--host 127.0.0.1 --port 1444 --link-ip 127.0.0.1 --dc-ip 2:149.154.167.220 --dc-ip 4:149.154.167.220 --default-domains --quiet"
                    Thread({
                        try {
                            val error = NativeProxy.nativeStart(args)
                            if (error != null) {
                                getSharedPreferences("gubin_tg_proxy", MODE_PRIVATE).edit()
                                    .putBoolean("running", false).putString("error", error).apply()
                                sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
                                    .putExtra("running", false).putExtra("error", error))
                                stopSelf(startId)
                            }
                        } catch (e: Exception) {
                            Log.e("GubinTelegram", "failed to start", e)
                            stopSelf(startId)
                        }
                    }, "gubin-tg-start").start()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val open = PendingIntent.getActivity(this, 1444, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("gubin-dpi · Telegram WS")
            .setContentText("Локальный прокси 127.0.0.1:1444")
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, notification)
    }
}
