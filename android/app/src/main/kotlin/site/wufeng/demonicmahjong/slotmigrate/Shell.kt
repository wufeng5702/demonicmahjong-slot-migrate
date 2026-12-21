package site.wufeng.demonicmahjong.slotmigrate

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

data class ShellOutput(
    val exitCode: Int,
    val stdout: ByteArray,
    val stderr: String,
) {
    val ok: Boolean get() = exitCode == 0

    fun stdoutText(): String = String(stdout, Charsets.UTF_8)
}

/**
 * Runs privileged commands through a Shizuku UserService (shell uid) or root.
 * When neither backend is available, callers fall back to direct file access
 * (only possible on Android 10 and below).
 */
object Shell {
    private const val TIMEOUT_SECONDS = 30L

    private var userService: IShellService? = null
    private var userServiceArgs: Shizuku.UserServiceArgs? = null
    private var userServiceConnection: ServiceConnection? = null
    private var onUserServiceChanged: (() -> Unit)? = null

    fun shizukuAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun shizukuGranted(): Boolean = try {
        shizukuAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun shizukuServiceReady(): Boolean = userService != null

    private val rootGranted: Boolean by lazy {
        try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0
        } catch (_: Throwable) {
            false
        }
    }

    fun hasShellAccess(): Boolean = (shizukuGranted() && userService != null) || rootGranted

    /** Binds the Shizuku UserService; [onChanged] runs when the connection changes. */
    fun bindUserService(context: Context, onChanged: () -> Unit = {}) {
        onUserServiceChanged = onChanged
        if (!shizukuGranted()) return
        if (userServiceConnection != null) {
            if (userService != null) onChanged()
            return
        }

        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShellService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(false)
            .version(1)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                userService = if (binder != null && binder.pingBinder()) {
                    IShellService.Stub.asInterface(binder)
                } else {
                    null
                }
                onUserServiceChanged?.invoke()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                userService = null
                onUserServiceChanged?.invoke()
            }
        }

        try {
            Shizuku.bindUserService(args, connection)
            userServiceArgs = args
            userServiceConnection = connection
        } catch (_: Throwable) {
            userService = null
            userServiceArgs = null
            userServiceConnection = null
        }
    }

    fun unbindUserService() {
        val args = userServiceArgs
        val connection = userServiceConnection
        if (args != null && connection != null) {
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (_: Throwable) {
                // Shizuku may already be gone.
            }
        }
        userService = null
        userServiceArgs = null
        userServiceConnection = null
        onUserServiceChanged = null
    }

    /** Drops a stale connection after the Shizuku binder died. */
    fun resetUserServiceIfDead() {
        if (!shizukuAvailable()) {
            userService = null
            userServiceArgs = null
            userServiceConnection = null
        }
    }

    /**
     * Runs [command] through `sh -c` as the shell user (Shizuku) or root.
     * Returns null when neither backend is available.
     */
    fun run(command: String): ShellOutput? {
        val service = userService
        if (shizukuGranted() && service != null) {
            return try {
                val raw = service.exec(command)
                val newline = raw.indexOf('\n')
                val code = raw.substring(0, if (newline >= 0) newline else raw.length).toIntOrNull() ?: -1
                val output = if (newline >= 0) raw.substring(newline + 1) else ""
                ShellOutput(code, output.toByteArray(Charsets.UTF_8), "")
            } catch (t: Throwable) {
                ShellOutput(-1, ByteArray(0), t.message ?: t.toString())
            }
        }

        if (rootGranted) {
            return try {
                collect(Runtime.getRuntime().exec(arrayOf("su", "-c", command)))
            } catch (t: Throwable) {
                ShellOutput(-1, ByteArray(0), t.message ?: t.toString())
            }
        }

        return null
    }

    fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

    private fun collect(process: Process): ShellOutput {
        val stderr = StringBuilder()
        val reader = Thread {
            try {
                process.errorStream.bufferedReader().forEachLine { stderr.appendLine(it) }
            } catch (_: Throwable) {
                // The process may have exited and closed the stream.
            }
        }
        reader.start()

        val stdout = process.inputStream.readBytes()
        val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
        }
        reader.join(1000)

        return ShellOutput(
            exitCode = if (finished) process.exitValue() else -1,
            stdout = stdout,
            stderr = stderr.toString(),
        )
    }
}
