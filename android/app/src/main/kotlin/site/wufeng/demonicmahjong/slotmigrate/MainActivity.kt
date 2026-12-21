package site.wufeng.demonicmahjong.slotmigrate

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.TextUtils
import android.util.TypedValue
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private companion object {
        const val SHIZUKU_REQUEST_CODE = 1001
        const val PICK_DB_REQUEST_CODE = 1002
        const val STORAGE_REQUEST_CODE = 1003
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_SITE = "https://shizuku.rikka.app/"
    }

    private lateinit var statusView: TextView
    private lateinit var listContainer: LinearLayout
    private lateinit var scanButton: Button
    private lateinit var manualButton: Button
    private lateinit var exportButton: Button
    private val checkboxes = mutableListOf<CheckBox>()
    private var suppressCheck = false
    private var shizukuListenerAdded = false

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_REQUEST_CODE) {
                runOnUiThread {
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        onScanClicked()
                    } else {
                        setStatus("未授权 Shizuku。")
                        showShizukuHelp()
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        ensureShizukuListener()

        if (Build.VERSION.SDK_INT <= 29) {
            val needed = mutableListOf<String>()
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.READ_EXTERNAL_STORAGE
            }
            if (Build.VERSION.SDK_INT <= 28 &&
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.WRITE_EXTERNAL_STORAGE
            }
            if (needed.isNotEmpty()) {
                requestPermissions(needed.toTypedArray(), STORAGE_REQUEST_CODE)
            }
        }

        setStatus("先完全退出游戏，再点「扫描存档」。")
        updateExportButton()
    }

    override fun onResume() {
        super.onResume()
        ensureShizukuListener()
        Shell.resetUserServiceIfDead()
        if (Shell.shizukuGranted() && !Shell.shizukuServiceReady()) {
            Shell.bindUserService(this)
        }
    }

    override fun onDestroy() {
        if (shizukuListenerAdded) {
            try {
                Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
            } catch (_: Throwable) {
                // Shizuku may have stopped.
            }
        }
        Shell.unbindUserService()
        super.onDestroy()
    }

    private fun ensureShizukuListener() {
        if (shizukuListenerAdded || !Shell.shizukuAvailable()) return
        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
            shizukuListenerAdded = true
        } catch (_: Throwable) {
            // Shizuku is not ready yet; retried on the next resume.
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { fitsSystemWindows = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "存档迁移助手"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(getColor(R.color.text))
            typeface = Typeface.DEFAULT_BOLD
        })

        root.addView(TextView(this).apply {
            text = "从安卓手机提取《我在地府打麻将》存档，转换为 Steam 版本并打包分享。"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(getColor(R.color.muted))
            setPadding(0, dp(6), 0, dp(18))
        })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scanButton = Button(this).apply {
            text = "扫描存档"
            setOnClickListener { onScanClicked() }
        }
        manualButton = Button(this).apply {
            text = "手动导入 game.db"
            setOnClickListener { pickDbFile() }
        }
        exportButton = Button(this).apply {
            text = "导出并分享"
            setOnClickListener { exportAndShare() }
        }
        buttons.addView(scanButton)
        buttons.addView(manualButton)
        buttons.addView(exportButton)
        root.addView(buttons)

        statusView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.muted))
            setPadding(0, dp(14), 0, dp(14))
            setTextIsSelectable(true)
        }
        root.addView(statusView)

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer)
    }

    private fun onScanClicked() {
        if (Build.VERSION.SDK_INT <= 29 &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), STORAGE_REQUEST_CODE)
            return
        }

        val canReadDirectly = Build.VERSION.SDK_INT <= 29
        if (!canReadDirectly && !Shell.hasShellAccess()) {
            when {
                Shell.shizukuGranted() -> {
                    setStatus("正在连接 Shizuku 服务…")
                    Shell.bindUserService(this) {
                        runOnUiThread {
                            if (Shell.shizukuServiceReady()) {
                                scan()
                            } else {
                                setStatus("Shizuku 服务连接失败，请重试。")
                            }
                        }
                    }
                }
                Shell.shizukuAvailable() -> {
                    ensureShizukuListener()
                    try {
                        Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
                    } catch (t: Throwable) {
                        setStatus("请求 Shizuku 权限失败: ${t.message}")
                    }
                }
                else -> showShizukuHelp()
            }
            return
        }
        scan()
    }

    private fun scan() {
        setBusy(true, "正在扫描存档…")
        Thread {
            val result = try {
                SaveScanner.scan(this)
            } catch (t: Throwable) {
                ScanResult(warnings = listOf("扫描出错: ${t.message}"))
            }
            runOnUiThread {
                render(result, "扫描完成")
                setBusy(false)
            }
        }.start()
    }

    private fun render(result: ScanResult, title: String) {
        listContainer.removeAllViews()
        checkboxes.clear()
        suppressCheck = false

        result.sources.forEach { addSourceCard(it) }

        val total = result.sources.sumOf { it.slots.size }
        val summary = if (result.sources.isEmpty()) {
            title
        } else {
            "$title：${result.sources.size} 份存档，共 $total 个档位"
        }
        setStatus((listOf(summary) + result.warnings).joinToString("\n"))
        updateExportButton()
    }

    private fun addSourceCard(source: SaveSource) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBackground(getColor(R.color.card), dp(12).toFloat())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10) }
        }

        card.addView(TextView(this).apply {
            text = sourceLabel(source.path)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(getColor(R.color.text))
            typeface = Typeface.DEFAULT_BOLD
        })

        card.addView(TextView(this).apply {
            text = source.path
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(getColor(R.color.muted))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(4), 0, dp(8))
        })

        if (source.slots.isEmpty()) {
            card.addView(TextView(this).apply {
                text = "没有可用的 slot 数据"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(getColor(R.color.muted))
            })
        }

        source.slots.forEach { row ->
            val box = CheckBox(this).apply {
                tag = row
                text = "Slot${row.slotIndex} · 账号 ${row.userAccount.ifBlank { "未知" }} · ${formatSize(row.sizeBytes)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setOnCheckedChangeListener { _, checked -> onSlotChecked(this, row, checked) }
            }
            checkboxes += box
            card.addView(box)

            if (row.preview.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = row.preview
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(getColor(R.color.muted))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(36), 0, 0, dp(4))
                })
            }
        }

        listContainer.addView(card)
    }

    private fun onSlotChecked(box: CheckBox, row: SlotRow, checked: Boolean) {
        if (!checked || suppressCheck) {
            updateExportButton()
            return
        }
        suppressCheck = true
        checkboxes.forEach { other ->
            val otherRow = other.tag as? SlotRow
            if (other !== box && other.isChecked && otherRow?.slotIndex == row.slotIndex) {
                other.isChecked = false
            }
        }
        suppressCheck = false
        updateExportButton()
    }

    private fun updateExportButton() {
        val selected = checkboxes.count { it.isChecked }
        exportButton.isEnabled = selected > 0
        exportButton.text = if (selected > 0) "导出并分享（$selected 个档位）" else "导出并分享"
    }

    private fun exportAndShare() {
        val selections = checkboxes.filter { it.isChecked }.map { it.tag as SlotRow }
        if (selections.isEmpty()) return

        setBusy(true, "正在打包…")
        Thread {
            val result = runCatching { Exporter.export(this, selections) }
            runOnUiThread {
                setBusy(false)
                result.onSuccess { zip ->
                    val saved = Exporter.saveToDownloads(this, zip)
                    val savedHint = if (saved) "，已另存到下载目录" else ""
                    setStatus("已生成 ${zip.name}（${formatSize(zip.length().toInt())}）$savedHint，请选择分享方式。")
                    Exporter.share(this, zip)
                }.onFailure {
                    setStatus("打包失败: ${it.message}")
                }
            }
        }.start()
    }

    private fun pickDbFile() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            },
            PICK_DB_REQUEST_CODE,
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_DB_REQUEST_CODE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        val name = queryDisplayName(uri)
        setBusy(true, "正在读取 $name…")
        Thread {
            val result = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    SaveScanner.importPicked(this, input, name)
                } ?: error("无法打开文件")
            }
            runOnUiThread {
                setBusy(false)
                result.onSuccess { render(ScanResult(listOf(it)), "导入完成") }
                    .onFailure { setStatus("导入失败: ${it.message}") }
            }
        }.start()
    }

    private fun queryDisplayName(uri: Uri): String {
        var name = "导入的 game.db"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getString(0) ?: name
            }
        }
        return name
    }

    private fun setBusy(busy: Boolean, message: String? = null) {
        scanButton.isEnabled = !busy
        manualButton.isEnabled = !busy
        exportButton.isEnabled = !busy && checkboxes.any { it.isChecked }
        if (!busy) updateExportButton()
        if (message != null) setStatus(message)
    }

    private fun setStatus(message: String) {
        statusView.text = message
    }

    @Suppress("DEPRECATION")
    private fun showShizukuHelp() {
        val installed = try {
            packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

        AlertDialog.Builder(this)
            .setTitle("需要 Shizuku")
            .setMessage(
                "Android 11 及以上无法直接读取 Android/data。\n\n" +
                    "1. 安装并打开 Shizuku\n" +
                    "2. 在开发者选项中开启「无线调试」\n" +
                    "3. 在 Shizuku 中配对并启动服务\n" +
                    "4. 回到本应用，点「扫描存档」并授权",
            )
            .setPositiveButton(if (installed) "打开 Shizuku" else "打开官网") { _, _ ->
                if (installed) {
                    val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                    if (launch != null) startActivity(launch) else openShizukuSite()
                } else {
                    openShizukuSite()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openShizukuSite() {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_SITE)))
    }

    private fun sourceLabel(path: String): String = when {
        path.contains("tap_sandbox_sd") -> "TapTap 沙箱"
        path.startsWith("/") -> "独立安装"
        else -> "手动导入"
    }

    private fun formatSize(bytes: Int): String = when {
        bytes >= 1 shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1 shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun roundedBackground(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
