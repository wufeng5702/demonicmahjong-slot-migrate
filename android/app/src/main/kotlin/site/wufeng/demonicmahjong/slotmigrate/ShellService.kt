package site.wufeng.demonicmahjong.slotmigrate

/**
 * Runs inside the Shizuku UserService process, which has shell (or root) uid.
 * The process is started by Shizuku, not by the app.
 */
class ShellService : IShellService.Stub() {

    override fun destroy() {
        System.exit(0)
    }

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            "$exitCode\n$output"
        } catch (t: Throwable) {
            "-1\n${t.message ?: t}"
        }
    }
}
