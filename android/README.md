# Android 伴侣应用

Windows 迁移工具的侧载伴侣应用。它从手机读取游戏数据库，让用户选择档位，转换为 `Slot{0,1,2}.json`，把 zip 另存到下载目录并打开分享面板。zip 内包含 JSON 文件、`migrate.ps1` 和说明文档。

## 环境要求

- JDK 17
- Android SDK platform 35 与 build-tools 35
- Android 11 及以上读取 `Android/data` 需要 Shizuku（或 root）

## 构建

```powershell
cd android
.\gradlew.bat :app:assembleDebug
```

APK 输出到 `app\build\outputs\apk\debug\app-debug.apk`。

`local.properties`（SDK 路径）已被 gitignore，需要本地创建或设置 `ANDROID_HOME`。

## Shizuku

1. 安装并打开 Shizuku。
2. 在开发者选项中开启「无线调试」。
3. 在 Shizuku 中配对并启动服务。
4. 打开本应用，点击「扫描存档」并授权。

Android 10 及以下只需存储权限即可直接读取存档目录，无需 Shizuku。
