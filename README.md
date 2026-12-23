# 我在地府打麻将 · 存档迁移

一个 Windows 小工具，用来在《我在地府打麻将》的**手机、Steam、Epic** 存档之间搬运进度。

![应用截图](images/app.webp)

## 能做什么

| 方向 | 说明 |
| --- | --- |
| 手机 → Steam | 从手机读取 `game.db`，写入 Steam 云存档目录 |
| Steam → Epic | 读取 Steam 的 `Slot*.json`，写入 Epic 的 `game.db` |
| Epic → Steam | 从 Epic 的 `game.db` 读取档位，写入 Steam 云存档目录 |

Epic 与手机的存档格式相同，可以直接复制文件，不需要工具。具体步骤见应用首页的「Epic ↔ 手机」说明。

## 下载

- **Windows**：[demonicmahjong-slot-migrate.exe](https://github.com/wufeng5702/demonicmahjong-slot-migrate/releases/latest/download/demonicmahjong-slot-migrate.exe)
- **Android（可选）**：[demonicmahjong-slot-migrate.apk](https://github.com/wufeng5702/demonicmahjong-slot-migrate/releases/latest/download/demonicmahjong-slot-migrate.apk)

系统要求：Windows 10 / 11。桌面端是独立 exe，不需要安装。

也可以在 [demonicmahjong.wufeng.site](https://demonicmahjong.wufeng.site) 找到下载入口。

> exe 没有代码签名，Windows SmartScreen 可能提示“未知发布者”，选择“更多信息 → 仍要运行”即可。
> APK 是自签名，安装时需要允许文件管理器“安装未知应用”。

## 使用前准备

### Windows

1. 下载 exe，放到任意目录，双击运行。
2. 如果被 SmartScreen 拦截，按上面的方式放行。

### 手机端 APK（可选）

如果电脑端无法通过 USB / Wi-Fi 读取手机文件，可以在手机上安装这个伴侣应用：它通过 Shizuku 找到 `game.db`，选择档位后生成迁移包（`Slot*.json` + 迁移脚本）并分享到电脑。

1. 安装 APK。
2. 安装 [Shizuku](https://shizuku.rikka.app/)，按它的提示开启开发者选项中的「无线调试」，并启动服务。
3. 打开本应用，授权 Shizuku。

桌面端的「手机 → Steam」不需要安装它：直接用 USB、Wi-Fi 或手动选择文件即可。

## 三种迁移场景

### 1. 手机 → Steam

![手机 → Steam](images/phone_to_steam.webp)

1. 打开桌面端，点「手机 → Steam」。
2. 连接手机，任选一种方式：
   - **USB**：用数据线连接手机，开启 USB 调试，点「自动从手机获取」
   - **Wi-Fi**：点「通过 Wi-Fi 获取」，在手机浏览器打开显示的地址并上传 `game.db`
   - **手动**：先把 `game.db` 复制到电脑，再点「手动选择 game.db」
3. 在表格中勾选要迁移的档位。
4. 点「开始迁移」。

### 2. Steam → Epic

![Steam → Epic](images/steam_to_epic.webp)

1. 点「Steam → Epic」。
2. 确认 Steam 来源目录（通常自动检测；多个账号时从下拉框选择），点「读取 Steam 存档」。
3. 确认 Epic 目标路径。
4. 勾选档位，点「开始迁移」。

> 迁移前请**完全退出游戏和 Epic**。程序会自动备份 `game.db`。

### 3. Epic → Steam

1. 点「Epic → Steam」。
2. 点「读取 Epic 档位」。
3. 选择 Steam 目标目录。
4. 勾选档位，点「开始迁移」。

## 存档位置

- **手机**：`/sdcard/Android/data/com.itaotuo.wodima/files/game.db`
  - TapTap 版本：`/sdcard/Android/data/com.taptap/files/tap_sandbox_sd/0/Android/data/com.itaotuo.wodima/files/game.db`
- **Steam**：`<Steam 安装目录>\userdata\<账号>\3444020\remote\`
- **Epic**：`%USERPROFILE%\AppData\LocalLow\Boxed Lightning Games\Demonic Mahjong\game.db`

## 安全说明

- 所有操作都在本机完成，不会上传存档。
- 每次写入前都会自动备份：
  - Steam：`SlotX.json.<时间>.bak`
  - Epic：`game.db.<时间>.bak`
- 迁移会**覆盖**目标存档，请先确认方向，尤其是目标端存档更新的时候。

## 常见问题

**手机扫码上传失败（`net::ERR_CONNECTION_ABORTED`）**

通常是 Windows 防火墙在「公用网络」下拦截了入站连接。把当前网络改为专用：

```powershell
Set-NetConnectionProfile -NetworkCategory Private
```

**adb 提示找不到设备或未授权**

- 手机已开启「开发者选项 → USB 调试」
- 数据线连接模式选择「文件传输」
- 在手机上点「允许」
- 小米系手机安装 APK 时还需要开启「USB 安装」

**Shizuku 没有运行**

Shizuku 在重启手机后通常需要重新启动。打开 Shizuku，按提示重新配对或启动即可。

**扫描不到 `game.db`**

- 游戏至少运行过一次
- 手机与电脑连接正常
- 路径正确（TapTap 用户注意沙箱路径）

**迁移后游戏里没有变化**

- 确认选中的是正确的 Steam 账号目录
- 完全退出游戏后重新进入
- 查看迁移结果里的备份路径，确认确实写入成功

## 反馈

- 问题反馈：[GitHub Issues](https://github.com/wufeng5702/demonicmahjong-slot-migrate/issues)
- 导航页：[demonicmahjong.wufeng.site](https://demonicmahjong.wufeng.site)

## 许可证

[MIT](LICENSE)
