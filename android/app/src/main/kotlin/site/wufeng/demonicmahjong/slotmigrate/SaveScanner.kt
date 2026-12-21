package site.wufeng.demonicmahjong.slotmigrate

import android.content.Context
import android.os.Build
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SaveSource(
    val path: String,
    val slots: List<SlotRow>,
)

data class ScanResult(
    val sources: List<SaveSource> = emptyList(),
    val warnings: List<String> = emptyList(),
)

object SaveScanner {
    private const val GAME_PACKAGE = "com.itaotuo.wodima"
    private const val EXTERNAL_ROOT = "/sdcard/Android/data"

    private const val FIND_COMMAND =
        "find /sdcard/Android/data -name game.db -path '*$GAME_PACKAGE*' 2>/dev/null"

    fun scan(context: Context): ScanResult {
        val warnings = mutableListOf<String>()
        val paths = LinkedHashSet<String>()

        val shell = Shell.run(FIND_COMMAND)
        if (shell != null) {
            val found = shell.stdoutText().lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            paths += found
            if (found.isEmpty() && !shell.ok) {
                val detail = shell.stderr.trim().ifEmpty { shell.stdoutText().trim() }
                warnings += "扫描失败: ${detail.ifEmpty { "exit ${shell.exitCode}" }}"
            }
        } else if (Build.VERSION.SDK_INT > 29) {
            return ScanResult(warnings = listOf("需要 Shizuku 或 root 权限才能读取 Android/data。"))
        }

        if (Build.VERSION.SDK_INT <= 29) {
            paths += directCandidates()
        }

        if (paths.isEmpty()) {
            warnings += "没有找到 game.db。请确认游戏已安装并至少运行过一次。"
            return ScanResult(warnings = warnings)
        }

        val sources = paths.mapNotNull { path ->
            when (val imported = importFile(context, path)) {
                is ImportResult.Success -> try {
                    SaveSource(path, SlotDb.read(imported.file))
                } catch (t: Throwable) {
                    warnings += "$path: 无法读取存档 (${t.message})"
                    null
                }
                is ImportResult.Failure -> {
                    warnings += "$path: ${imported.message}"
                    null
                }
            }
        }
        return ScanResult(sources, warnings)
    }

    /** Imports a database picked through the system file picker. */
    fun importPicked(context: Context, input: InputStream, displayName: String): SaveSource {
        val dir = newInboxDir(context) ?: error("无法创建临时目录")
        val target = File(dir, "game.db")
        input.use { source -> target.outputStream().use { source.copyTo(it) } }
        return SaveSource(displayName, SlotDb.read(target))
    }

    private sealed interface ImportResult {
        data class Success(val file: File) : ImportResult
        data class Failure(val message: String) : ImportResult
    }

    private fun importFile(context: Context, sourcePath: String): ImportResult {
        val dir = newInboxDir(context) ?: return ImportResult.Failure("无法创建临时目录")
        val target = File(dir, "game.db")

        if (Shell.hasShellAccess()) {
            val command = buildString {
                append("mkdir -p ${Shell.quote(dir.path)} && ")
                append("cp -f ${Shell.quote(sourcePath)} ${Shell.quote(target.path)}")
                for (suffix in listOf("-wal", "-shm")) {
                    append("; [ -f ${Shell.quote(sourcePath + suffix)} ] && ")
                    append("cp -f ${Shell.quote(sourcePath + suffix)} ${Shell.quote(target.path + suffix)} || true")
                }
            }
            val result = Shell.run(command)
            if (result == null || !result.ok || !target.isFile) {
                val detail = result?.stderr?.trim().orEmpty()
                    .ifEmpty { result?.stdoutText()?.trim().orEmpty() }
                    .ifEmpty { "复制失败" }
                return ImportResult.Failure(detail)
            }
            return ImportResult.Success(target)
        }

        return try {
            File(sourcePath).copyTo(target, overwrite = true)
            for (suffix in listOf("-wal", "-shm")) {
                val extra = File(sourcePath + suffix)
                if (extra.isFile) {
                    extra.copyTo(File(target.path + suffix), overwrite = true)
                }
            }
            ImportResult.Success(target)
        } catch (t: Throwable) {
            ImportResult.Failure(t.message ?: "复制失败")
        }
    }

    private fun directCandidates(): List<String> {
        val out = mutableListOf<String>()
        val root = File(EXTERNAL_ROOT)

        val direct = File(root, "$GAME_PACKAGE/files/game.db")
        if (direct.isFile) out += direct.path

        File(root, "com.taptap/files/tap_sandbox_sd").listFiles()?.forEach { instance ->
            val file = File(instance, "Android/data/$GAME_PACKAGE/files/game.db")
            if (file.isFile) out += file.path
        }
        return out
    }

    private fun newInboxDir(context: Context): File? {
        val base = context.getExternalFilesDir(null) ?: return null
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val dir = File(base, "inbox/$stamp")
        return if (dir.mkdirs() || dir.isDirectory) dir else null
    }
}
