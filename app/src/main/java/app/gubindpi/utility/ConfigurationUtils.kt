package app.gubindpi.utility

import android.content.Context
import app.gubindpi.core.ByeDpiProxyCmdPreferences
import app.gubindpi.data.Configuration

fun testConfiguration(context: Context, command: String, host: String, port: Int): Configuration {
    val args = ByeDpiProxyCmdPreferences(context, command, host, port).args.toList()
    val (commandHost, commandPort) = args.checkIpAndPortInArgs()
    return Configuration(
        args,
        commandHost ?: host,
        commandPort?.toInt() ?: port,
        blockQuic = context.getPreferences().getBoolean("gubin_block_quic", false),
    )
}
