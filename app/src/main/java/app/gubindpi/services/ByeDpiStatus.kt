package app.gubindpi.services

import app.gubindpi.data.AppStatus
import app.gubindpi.data.Mode

var appStatus = AppStatus.Halted to Mode.VPN
    private set

fun setStatus(status: AppStatus, mode: Mode) {
    appStatus = status to mode
}
