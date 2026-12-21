package app.gubindpi.core

class ByeDpiProxy {
    companion object {
        init {
            System.loadLibrary("byedpi")
        }
    }

    fun startProxy(args: Array<String>): Int = jniStartProxy(args)

    fun setBlockQuic(enabled: Boolean) = jniSetBlockQuic(enabled)

    fun stopProxy(): Int {
        return jniStopProxy()
    }

    private external fun jniStartProxy(args: Array<String>): Int
    private external fun jniStopProxy(): Int
    private external fun jniSetBlockQuic(enabled: Boolean)
}
