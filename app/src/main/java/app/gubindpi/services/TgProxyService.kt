package app.gubindpi.services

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.gubindpi.R
import app.gubindpi.activities.MainActivity
import app.gubindpi.core.NativeProxy
import app.gubindpi.data.TgProxySettings

class TgProxyService : Service() {
    companion object {
        const val ACTION_START = "app.gubindpi.tg.START"
        const val ACTION_STOP = "app.gubindpi.tg.STOP"
        const val ACTION_RESTART = "app.gubindpi.tg.RESTART"
        const val ACTION_STATUS = "app.gubindpi.tg.STATUS"
        private const val TAG = "GubinTelegram"
        private const val CHANNEL = "gubin_tg_proxy"
        private const val NOTIFICATION_ID = 1444
        private const val MAX_START_RETRIES = 15
        private const val RETRY_DELAY_MS = 200L

        fun start(context: Context) {
            val intent = Intent(context, TgProxyService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TgProxyService::class.java).setAction(ACTION_STOP))
        }

        fun restart(context: Context) {
            val intent = Intent(context, TgProxyService::class.java).setAction(ACTION_RESTART)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val nativeLock = Any()
    @Volatile private var startGeneration = 0L
    private var startWorker: Thread? = null
    private var startWorkerGeneration = -1L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NativeProxy.initialize(this)
        System.loadLibrary("tg_ws_proxy_jni")
        val manager = ContextCompat.getSystemService(this, NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.tg_proxy_notification_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE).edit {
                    putBoolean(TgProxySettings.KEY_ENABLED, false)
                    putBoolean("running", false)
                    remove("link")
                    remove("error")
                }
                synchronized(nativeLock) {
                    startGeneration++
                    NativeProxy.nativeStop()
                }
                sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra("running", false))
                stopForegroundCompat()
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_RESTART, null -> {
                val restarting = intent?.action == ACTION_RESTART
                val prefs = getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE)
                if (intent == null && !prefs.getBoolean(TgProxySettings.KEY_ENABLED, false)) {
                    stopForegroundCompat()
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                prefs.edit {
                    if (intent != null) putBoolean(TgProxySettings.KEY_ENABLED, true)
                    remove("error")
                    if (restarting) {
                        putBoolean("running", false)
                        remove("link")
                    }
                }
                startForegroundCompat()
                if (restarting) {
                    synchronized(nativeLock) {
                        startGeneration++
                        NativeProxy.nativeStop()
                    }
                }
                queueNativeStart(startId)
            }
            else -> {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        synchronized(nativeLock) {
            startGeneration++
            try {
                NativeProxy.nativeStop()
            } catch (e: Exception) {
                Log.w(TAG, "stop during service destruction", e)
            }
        }
        super.onDestroy()
    }

    private fun queueNativeStart(startId: Int) {
        synchronized(nativeLock) {
            if (NativeProxy.nativeIsRunning()) return
            if (startWorker?.isAlive == true && startWorkerGeneration == startGeneration) return

            val generation = ++startGeneration
            startWorkerGeneration = generation
            startWorker = Thread({ runNativeStart(generation, startId) }, "gubin-tg-start").apply { start() }
        }
    }

    private fun runNativeStart(generation: Long, startId: Int) {
        val preferences = getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE)
        val args = TgProxySettings.buildArgs(preferences)
        repeat(MAX_START_RETRIES + 1) { attempt ->
            val error = synchronized(nativeLock) {
                if (generation != startGeneration ||
                    !getSharedPreferences("gubin_tg_proxy", MODE_PRIVATE).getBoolean("gubin_tg_proxy_enabled", false)
                ) return
                if (NativeProxy.nativeIsRunning()) return
                NativeProxy.nativeStart(args)
            }

            if (error == null) return
            if (error.contains("still stopping", ignoreCase = true) && attempt < MAX_START_RETRIES) {
                try {
                    Thread.sleep(RETRY_DELAY_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
                return@repeat
            }
            failStart(generation, startId, error)
            return
        }
        failStart(generation, startId, "Telegram proxy is still stopping; try again")
    }

    private fun failStart(generation: Long, startId: Int, error: String) {
        synchronized(nativeLock) {
            if (generation != startGeneration) return
            getSharedPreferences("gubin_tg_proxy", MODE_PRIVATE).edit {
                putBoolean("running", false)
                remove("link")
                putString("error", error)
            }
            sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
                .putExtra("running", false).putExtra("error", error))
        }
        android.os.Handler(mainLooper).post {
            if (generation == startGeneration) {
                stopForegroundCompat()
                stopSelfResult(startId)
            }
        }
    }

    private fun startForegroundCompat() {
        val open = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val port = TgProxySettings.port(getSharedPreferences(TgProxySettings.PREFS_NAME, MODE_PRIVATE))
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.tg_proxy_notification_title))
            .setContentText(getString(R.string.tg_proxy_notification_text, port))
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}
