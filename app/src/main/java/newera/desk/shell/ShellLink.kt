package newera.desk.shell

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import newera.desk.BuildConfig
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The app's handle on [ShellService]. One per process; binding is shared by the service and the desktop. */
object ShellLink {
    private const val TAG = "NewEraShellLink"

    enum class Access { NOT_RUNNING, NOT_GRANTED, GRANTED }

    @Volatile var service: IShellService? = null
        private set
    private var ready = CountDownLatch(1)

    private val args = Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name))
        .daemon(false)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) return
            service = IShellService.Stub.asInterface(binder)
            ready.countDown()
            Log.i(TAG, "shell service connected")
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            ready = CountDownLatch(1)
            Log.i(TAG, "shell service disconnected")
        }
    }

    fun access(): Access = when {
        !Shizuku.pingBinder() -> Access.NOT_RUNNING
        Shizuku.isPreV11() -> Access.NOT_GRANTED
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Access.NOT_GRANTED
        else -> Access.GRANTED
    }

    fun requestAccess(code: Int) {
        if (Shizuku.pingBinder() && !Shizuku.isPreV11()) Shizuku.requestPermission(code)
    }

    /** Blocks until the shell service is up. Call off the main thread. */
    fun connect(timeoutMs: Long = 10_000): IShellService? {
        service?.let { return it }
        if (access() != Access.GRANTED) return null
        Shizuku.bindUserService(args, connection)
        ready.await(timeoutMs, TimeUnit.MILLISECONDS)
        return service
    }

    fun disconnect() {
        runCatching { service?.release() }
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        service = null
        ready = CountDownLatch(1)
    }
}
