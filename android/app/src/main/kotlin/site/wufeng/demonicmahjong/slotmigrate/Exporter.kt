package site.wufeng.demonicmahjong.slotmigrate

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Exporter {
    private val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    fun export(context: Context, selections: List<SlotRow>): File {
        require(selections.isNotEmpty()) { "没有选择任何档位" }
        val indexes = selections.map { it.slotIndex }
        require(indexes.size == indexes.toSet().size) { "每个档位只能选择一份存档" }
        indexes.forEach { require(it in 0..2) { "无效档位: $it" } }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val exportRoot = File(context.cacheDir, "exports")
        if (!exportRoot.isDirectory && !exportRoot.mkdirs()) {
            error("无法创建导出目录")
        }

        val workDir = File(exportRoot, stamp)
        if (!workDir.mkdirs()) error("无法创建导出目录")

        selections.forEach { row ->
            File(workDir, "Slot${row.slotIndex}.json").writeText(row.json, Charsets.UTF_8)
        }
        context.assets.open("migrate.ps1").use { input ->
            File(workDir, "migrate.ps1").outputStream().use { output ->
                output.write(utf8Bom)
                input.copyTo(output)
            }
        }
        writeTextWithBom(File(workDir, "README.txt"), buildReadme(selections))

        val zip = File(exportRoot, "wodima-saves-$stamp.zip")
        ZipOutputStream(BufferedOutputStream(zip.outputStream())).use { out ->
            workDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                out.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return zip
    }

    /**
     * Saves a copy to the public Downloads folder so the user keeps the zip
     * even if the share target is cancelled.
     */
    fun saveToDownloads(context: Context, zip: File): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, zip.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    zip.inputStream().use { it.copyTo(output) }
                } ?: return false
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.isDirectory && !dir.mkdirs()) return false
                zip.copyTo(File(dir, zip.name), overwrite = true)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun share(context: Context, zip: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享迁移包"))
    }

    private fun writeTextWithBom(file: File, text: String) {
        file.outputStream().use { output ->
            output.write(utf8Bom)
            output.write(text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun buildReadme(selections: List<SlotRow>): String {
        val slots = selections.map { it.slotIndex }.sorted().joinToString(", ") { "Slot$it" }
        return """
            我在地府打麻将 - 存档迁移包
            生成时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}
            包含: $slots

            使用步骤:
            1. 解压 zip 到任意目录。
            2. 完全退出游戏和 Steam（避免云存档覆盖）。
            3. 右键 migrate.ps1 -> 使用 PowerShell 运行，或执行:
               powershell -ExecutionPolicy Bypass -File .\migrate.ps1
            4. 脚本会自动定位 Steam 存档目录，并在覆盖前备份原有 Slot*.json。
            5. 重新启动游戏确认。

            也可以使用桌面端 demonicmahjong-slot-migrate.exe 完成同样的迁移。
        """.trimIndent()
    }
}
