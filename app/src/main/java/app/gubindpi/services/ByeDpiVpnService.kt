package app.gubindpi.services

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import android.widget.Toast
import app.gubindpi.R
import app.gubindpi.activities.MainActivity
import app.gubindpi.data.*
import app.gubindpi.receiver.ServiceActionReceiver
import app.gubindpi.utility.*

@SuppressLint("VpnServicePolicy")
class ByeDpiVpnService : VpnService() {
    companion object {
        internal const val FOREGROUND_SERVICE_ID = 1
        private const val PAUSE_NOTIFICATION_ID = 3
        private const val NOTIFICATION_CHANNEL_ID = "ByeDPIVpn"
        private const val TAG = "ByeDpiVpnService"
    }

    private val session by lazy { NativeSession(this, ::createTunnel) }

    override fun onCreate() {
        super.onCreate()
        registerNotificationChannel(this, NOTIFICATION_CHANNEL_ID, R.string.vpn_channel_name)
    }

    override fun onDestroy() {
        super.onDestroy()
        session.destroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        val systemBinder = super.onBind(intent)
        return when (intent.action) {
            SERVICE_INTERFACE -> systemBinder
            EngineProtocol.CONTROL_ACTION -> session.binder
            else -> null
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            START_ACTION -> {
                startForeground()
                session.onStarted()
            }
            null, SERVICE_INTERFACE, RESUME_ACTION -> {
                startForeground()
                session.onStarted()
                sendControl(START_ACTION)
            }
            STOP_ACTION -> {
                sendControl(STOP_ACTION)
                session.stop()
            }
            PAUSE_ACTION -> {
                sendControl(PAUSE_ACTION)
                session.stop()
            }
            else -> session.stop()
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        sendControl(STOP_ACTION)
        session.stop()
    }

    private fun startForeground() {
        val notifications = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notifications.cancel(PAUSE_NOTIFICATION_ID)
        val notification: Notification = createConnectionNotification(
            this,
            NOTIFICATION_CHANNEL_ID,
            R.string.notification_title,
            R.string.vpn_notification_content,
            Mode.VPN,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FOREGROUND_SERVICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(FOREGROUND_SERVICE_ID, notification)
        }
    }

    private fun createTunnel(configuration: Configuration): ParcelFileDescriptor {
        Log.d(TAG, "DNS: ${configuration.dns}")
        val builder = Builder()
        builder.setSession("gubin-dpi")
        builder.setConfigureIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        )

        builder.addAddress("10.10.10.1", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("198.18.0.2")
        if (configuration.ipv6) {
            builder.addAddress("fc00::1", 128)
                .addRoute("::", 0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        when (configuration.appListType) {
            "blacklist" -> {
                for (packageName in configuration.apps) {
                    try {
                        builder.addDisallowedApplication(packageName)
                    } catch (e: Exception) {
                        Log.e(TAG, "Не удалось добавить приложение $packageName в черный список", e)
                    }
                }

                builder.addDisallowedApplication(applicationContext.packageName)
            }

            "whitelist" -> {
                var allowedApplications = 0
                for (packageName in configuration.apps) {
                    if (packageName == applicationContext.packageName) continue
                    try {
                        builder.addAllowedApplication(packageName)
                        allowedApplications++
                    } catch (e: Exception) {
                        Log.e(TAG, "Не удалось добавить приложение $packageName в белый список", e)
                    }
                }
                if (allowedApplications == 0) {
                    Toast.makeText(this, R.string.vpn_whitelist_empty, Toast.LENGTH_LONG).show()
                    throw IllegalStateException(getString(R.string.vpn_whitelist_empty))
                }
            }

            "disable" -> {
                builder.addDisallowedApplication(applicationContext.packageName)
            }
        }
        try {
            builder.addDisallowedApplication(applicationContext.packageName)
        } catch (_: Exception) { }

        return builder.establish() ?: throw IllegalStateException("VPN connection failed")
    }

    private fun sendControl(action: String) {
        sendBroadcast(Intent(this, ServiceActionReceiver::class.java)
            .setAction(action)
            .putExtra("pid", Process.myPid())
            .putExtra(ServiceActionReceiver.EXTRA_MODE, Mode.VPN.name))
    }
}
