package app.gubindpi.activities

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.VpnService
import android.os.Bundle
import android.util.Log
import app.gubindpi.data.AppStatus
import app.gubindpi.data.Mode
import app.gubindpi.data.RESTART_ACTION
import app.gubindpi.data.START_ACTION
import app.gubindpi.data.STOP_ACTION
import app.gubindpi.receiver.ServiceActionReceiver
import app.gubindpi.services.ServiceManager
import app.gubindpi.services.appStatus
import app.gubindpi.utility.getCmdArgs
import app.gubindpi.utility.getPreferences
import app.gubindpi.utility.mode
import app.gubindpi.utility.setManualCmdArgs

class ToggleActivity : Activity() {

    companion object {
        private const val TAG = "ToggleServiceActivity"
    }

    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServiceManager.refresh(this)

        prefs = getPreferences()
        val strategy = intent.getStringExtra("strategy")
        val updated = updateStrategy(strategy)

        val onlyUpdate = intent.getBooleanExtra("only_update", false)
        val onlyStart = intent.getBooleanExtra("only_start", false)
        val onlyStop = intent.getBooleanExtra("only_stop", false)

        when {
            onlyUpdate -> {
                Log.i(TAG, "Only update strategy")
            }
            onlyStart -> {
                val (status) = appStatus
                if (status == AppStatus.Halted) {
                    startService()
                } else {
                    Log.i(TAG, "Service already running")
                }
            }
            onlyStop -> {
                val (status) = appStatus
                if (status == AppStatus.Running) {
                    stopService()
                } else {
                    Log.i(TAG, "Service already stopped")
                }
            }
            else -> {
                toggleService(updated)
            }
        }

        finish()
    }

    private fun startService() {
        val mode = prefs.mode()

        if (mode == Mode.VPN && VpnService.prepare(this) != null) {
            return
        }

        sendServiceAction(START_ACTION, mode)
        Log.i(TAG, "Toggle service start")
    }

    private fun restartService() {
        val mode = prefs.mode()

        if (mode == Mode.VPN && VpnService.prepare(this) != null) {
            return
        }

        sendServiceAction(RESTART_ACTION, mode)
        Log.i(TAG, "Toggle service start")
    }

    private fun stopService() {
        sendServiceAction(STOP_ACTION, appStatus.second)
        Log.i(TAG, "Toggle service stop")
    }

    private fun sendServiceAction(action: String, mode: Mode) {
        sendBroadcast(Intent(this, ServiceActionReceiver::class.java).setAction(action)
            .putExtra(ServiceActionReceiver.EXTRA_MODE, mode.name))
    }

    private fun toggleService(restart: Boolean) {
        val (status) = appStatus
        when (status) {
            AppStatus.Halted -> {
                startService()
            }
            AppStatus.Running -> {
                if (restart) {
                    restartService()
                } else {
                    stopService()
                }
            }
        }
    }

    private fun updateStrategy(strategy: String?): Boolean {
        if (strategy == null) return false
        val fallback = prefs.getCmdArgs()
        val networkKey = "gubin_strategy_${app.gubindpi.utility.strategyNetworkKey(this)}"
        val current = prefs.getString(networkKey, fallback) ?: fallback
        val hasNetworkOverrides = prefs.all.keys.any { it.startsWith("gubin_strategy_") }
        if (strategy != current || hasNetworkOverrides) {
            prefs.setManualCmdArgs(this, strategy)
            Log.i(TAG, "Strategy updated to: $strategy")
            return true
        }
        return false
    }
}
