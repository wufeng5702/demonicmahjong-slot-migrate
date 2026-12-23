# AGENTS.md

面向 AI 代理与人类贡献者的开发指南。用户文档见 [README.md](README.md)。

## 项目概览

《我在地府打麻将》的存档迁移工具，包含两个独立应用：

- **桌面端**（Windows，Wails v3 + Go + Vue 3）：在手机、Steam、Epic 之间迁移存档。
- **Android 伴侣应用**（`android/`，Kotlin）：通过 Shizuku 读取手机存档，选择档位后导出迁移包。

支持的迁移方向：

| 方向 | 来源 | 目标 | 目标写入方式 |
| --- | --- | --- | --- |
| 手机 → Steam | 手机 `game.db`（adb / Wi-Fi / 手动） | Steam `userdata/<id>/3444020/remote` | `Slot{0,1,2}.json` |
| Steam → Epic | Steam `Slot*.json` | Epic `game.db` | 原地更新 `slot` 表 |
| Epic → Steam | Epic `game.db` | Steam remote 目录 | `Slot{0,1,2}.json` |

Epic 与手机使用同一种 SQLite 结构，二者之间直接复制 `game.db` 即可，无需代码支持。

技术栈：

- **桌面后端**：Go 1.27.5，Wails v3.1.0
- **桌面前端**：Vue 3 + TypeScript + Vite，包管理器 `pnpm`
- **SQLite**：`modernc.org/sqlite`（纯 Go，无 CGO）
- **Android**：Kotlin，AGP 8.9.1，Gradle 8.14，compileSdk/targetSdk 35，minSdk 26
- **Android 特权**：Shizuku API 13.1.5（UserService）

## 存档模型

### 位置

- 手机：`/sdcard/Android/data/com.itaotuo.wodima/files/game.db`
  - TapTap 沙箱：`/sdcard/Android/data/com.taptap/files/tap_sandbox_sd/<n>/Android/data/com.itaotuo.wodima/files/game.db`
- Steam：`<Steam>/userdata/<steamID>/3444020/remote/`
  - `Slot0.json`、`Slot1.json`、`Slot2.json`、`Game.json`、`WorkbenchPaiMianBindList.json`
- Epic：`%USERPROFILE%\AppData\LocalLow\Boxed Lightning Games\Demonic Mahjong\game.db`

### 格式

- Steam 存档是 JSON 文件；手机和 Epic 是 SQLite 数据库，表结构一致：
  - `slot(id, slotIndex, userAccount, jsonString)`
  - `config(id, userAccount, jsonString, updatedAt)`
  - `backup(id, userAccount, slot0, slot1, slot2, config, insertedAt)`
  - `version(id)`
- `slot.jsonString` 与 Steam `Slot{N}.json` 是同一种 JSON（当前 `Version` 均为 9）。Epic 可能多一个 `MapStartEnabledDlcIds` 字段。
- Steam 的 `Game.json` 与数据库的 `config` 表字段一一对应。

### 迁移语义

- **Steam 目标**：备份已有 `Slot{N}.json` 后写入新文件。
- **Epic 目标**：备份整个 `game.db`（含 `-wal` / `-shm`），然后原地更新 `slot` 表，不替换数据库。
  - 一次迁移只产生一个数据库备份，多个档位共用。
  - 同一 `slotIndex` 有多行时拒绝猜测。
  - 目标存档版本高于来源时拒绝降级。
  - 每个档位独立事务，提交前 `integrity_check`，提交后读回校验。
- 写入前必须完全退出游戏（Epic 目标还要退出 Epic 启动器）。

## 仓库结构

```
.
├── main.go                        # 桌面端入口：注册 service、打开窗口
├── internal/
│   ├── android/
│   │   ├── android.go             # Service：AutoFetch / ReadSlots / Wi-Fi / PickDB
│   │   ├── adb.go                 # 内嵌 adb.exe、设备列表、拉取 game.db
│   │   ├── db.go                  # 读取 SQLite `slot` 表
│   │   ├── wifi.go                # 手机 Wi-Fi 上传用的 HTTP 服务
│   │   └── embedded/              # 内置 adb.exe + DLL（//go:embed）
│   ├── epic/epic.go               # Service：定位 Epic game.db、备份并原地更新 slot
│   ├── migrate/migrate.go         # Service：备份并写入 Slot{0,1,2}.json
│   └── steam/steam.go             # Service：注册表定位 Steam、扫描 userdata、读取 Slot
├── frontend/
│   ├── src/
│   │   ├── App.vue                # 顶层状态 + 方向选择 + 流程编排
│   │   ├── flow.ts                # Direction / Store / 任务定义
│   │   ├── components/            # TaskPicker、SteamPanel、EpicPanel、AndroidPanel、SlotTable、MigratePanel
│   │   └── main.ts
│   ├── bindings/                  # `wails3 generate bindings -ts` 生成，已提交
│   └── package.json
├── android/                       # Android 伴侣应用（独立 Gradle 工程）
│   └── app/src/main/
│       ├── aidl/.../IShellService.aidl
│       ├── assets/migrate.ps1
│       └── kotlin/site/wufeng/demonicmahjong/slotmigrate/
├── build/
│   ├── config.yml                 # Wails 项目配置与产品元数据
│   ├── appicon.png                # 图标源图
│   └── windows/                   # Windows Taskfile、NSIS / MSIX 模板、图标、info.json
├── images/                        # README 截图
├── Taskfile.yml                   # 根任务入口
├── .github/workflows/             # ci.yml、lint.yml、release.yml
└── .golangci.yaml
```

## 桌面端

Go service 通过 Wails 暴露给前端，均使用 `Request/Response` 信封：

| Service | 主要方法 | 作用 |
| --- | --- | --- |
| `android.Service` | `AutoFetchAndroidDB`、`ReadAndroidSlots`、`PickAndroidDBManually`、Wi-Fi 相关 | 获取手机 `game.db` |
| `steam.Service` | `Detect`、`PickRemoteManually`、`ReadSteamSlots` | 定位 Steam 目录、读取 `Slot*.json` |
| `epic.Service` | `Detect`、`Migrate` | 定位 Epic `game.db`、写入档位 |
| `migrate.Service` | `Migrate` | 备份并写入 Steam `Slot{N}.json` |

前端流程由 `flow.ts` 中的三个任务驱动：`android-steam`、`steam-epic`、`epic-steam`。每个任务定义 `source` 和 `target`，`App.vue` 据此渲染对应的来源/目标面板。

- 来源：`AndroidPanel`（手机）、`SteamPanel mode="source"`、`EpicPanel mode="source"`
- 目标：`SteamPanel mode="target"`、`EpicPanel mode="target"`
- 选择与执行：`SlotTable`、`MigratePanel`

## Android 伴侣应用

- 包名/命名空间：`site.wufeng.demonicmahjong.slotmigrate`
- 应用名：我在地府打麻将存档迁移
- 通过 Shizuku **UserService** 获得 shell 身份，而不是 `Shizuku.newProcess`（13.1.2 起已私有，官方计划移除）。
  - `IShellService.aidl` 定义 `exec()`，并包含 Shizuku 约定的 `destroy() = 16777114`。
  - `ShellService` 不是 Android `Service`，而是 `IShellService.Stub`，由 Shizuku 在 shell 进程中实例化。
  - `Shell.bindUserService()` 负责绑定，连接成功后自动继续扫描。
- 扫描 `/sdcard/Android/data` 下的 `game.db`，匹配 `com.itaotuo.wodima`，覆盖独立安装与 TapTap 沙箱。
- 复制 `game.db` 及 `-wal` / `-shm` 到应用外部目录，再读取 `slot` 表。
- 导出 zip：`Slot{N}.json` + `migrate.ps1` + `README.txt`，另存到下载目录并打开分享面板。
- `migrate.ps1` 在 zip 中以 **UTF-8 BOM** 写入，否则 Windows PowerShell 5.1 会把中文当 ANSI 解析。
- 启动图标是 adaptive icon（`mipmap-anydpi-v26` + 前景/背景 drawable）。

Android 构建：

```powershell
cd android
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintDebug
```

- `local.properties`（SDK 路径）已 gitignore；CI 用 `ANDROID_HOME`。
- 需要 JDK 17。
- 在模拟器上测试 Shizuku 时，可先通过 adb 启动 Shizuku 服务：

  ```sh
  pm_path=$(pm path moe.shizuku.privileged.api) && apk_path=${pm_path#package:} && $(dirname $apk_path)/lib/*/libshizuku.so
  ```

## 开发环境

- Go 1.27+
- Node.js 22+
- pnpm 11+
- golangci-lint v2.15+
- Wails v3 CLI（与 `go.mod` 中的库版本一致）：

  ```powershell
  go install github.com/wailsapp/wails/v3/cmd/wails3@v3.1.0
  ```

- Android 端另需 JDK 17、Android SDK 35 / build-tools 35。

## 常用命令

```powershell
# 桌面端开发模式
wails3 dev -config ./build/config.yml -port 9245
wails3 task dev

# 桌面端生产构建
wails3 build

# 打包安装包
wails3 task package              # NSIS（默认）
wails3 task package FORMAT=msix  # MSIX

# 前端
cd frontend
pnpm install
pnpm build      # vue-tsc --noEmit && vite build
pnpm lint
pnpm format
```

提交前完整验证：

```powershell
wails3 generate bindings -ts    # 改过 Go service 签名后
cd frontend; pnpm build; cd ..
go build .
go test ./...
golangci-lint run

cd android
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

`wails3 build` 会自动保证 bindings、前端构建、syso 生成和 Go 编译的顺序。

## Wails v3 约定

### 服务注册

需要 `*application.App` 的 service 必须先创建 app，再注入构造函数：

```go
app := application.New(application.Options{...})
app.RegisterService(application.NewService(android.NewService(app)))
```

不要注册零值结构体（`&android.Service{}`），否则 `app` 字段为 `nil`，调用时报 `app is not initialized`。不依赖 app 的 service（如 `epic.NewService()`）直接注册即可。

### Service 方法签名

所有暴露给前端的方法必须使用信封，即使载荷为空：

```go
func (s *Service) MethodName(req *MethodNameRequest) (*MethodNameResponse, error)
```

### Bindings

修改 Go service 签名或 model 字段后：

```powershell
wails3 generate bindings -ts
```

- 必须加 `-ts`，否则生成 `.js`，`vue-tsc` 会失败。
- 生成器默认 `-clean`，会清空输出目录。
- `frontend/bindings/` 的改动必须一起提交，CI 不运行生成器。

### 前端运行时

`@wailsio/runtime` 必须与 Wails 主版本一致（当前 `^3.1.0`），不要用 `latest`。

## 构建与嵌入

`main.go` 用 `//go:embed all:frontend/dist` 嵌入前端。必须先构建前端再 `go build`，否则二进制里是旧 UI。`wails3 build` 已经按正确顺序执行。

## 发布流程

- 版本标签：`v*`（annotated tag），例如 `v0.4.0`。
- Release workflow（`.github/workflows/release.yml`）：
  - Windows job：`wails3 build`，上传 `bin/*.exe`
  - Android job：`assembleDebug`，重命名为 `demonicmahjong-slot-migrate.apk` 后上传
- 产物文件名固定、不带版本号，配合 `releases/latest/download/<name>` 做永久链接：
  - `demonicmahjong-slot-migrate.exe`
  - `demonicmahjong-slot-migrate.apk`
- 发版前同步版本号：`build/config.yml`、`build/windows/info.json`、`wails.exe.manifest`、NSIS / MSIX 元数据、`android/app/build.gradle.kts`。
- 当前 APK 使用 debug 签名；正式分发前应配置 release keystore（keystore 不入库）。

## Git 约定

- 使用 [Conventional Commits](https://www.conventionalcommits.org/)：`feat:` `fix:` `refactor:` `docs:` `chore:` `build:` `ci:`。
- 提交信息用英文。
- 小步提交，一次只做一件事。
- **不直接向主分支提交**；先建分支。
- 只有在用户明确要求时才提交。
- 未经用户审核，不发布/提交/发送任何他人可见内容（issue、PR 评论、讨论帖、协作消息）。创建/编辑 PR 或 issue、推共享分支、加标签等对外操作也须先确认。

## 代码风格

- **Go**：`gofmt` + `gci`（import 分组），配置见 `.golangci.yaml`（`interface{}` → `any`、行宽 ≤ 380 等）。
- **换行符**：`.gitattributes` 强制 LF（Go/TS/Vue/YAML）。`gci` 对 CRLF 敏感，Windows 上 `core.autocrlf=true` 会污染文件。
- **前端**：Prettier + ESLint + `vue-tsc`；Husky `pre-commit` 对暂存的前端文件跑 `lint-staged`。
- **注释**：英文，且只在逻辑不明显时写。

## PowerShell

用户的 shell 是 Windows 上的 PowerShell。生成的命令必须兼容 PowerShell（不用 `&&`，用 `;`；换行用反引号；含空格的路径加引号）。

## CI

- `ci.yml`：安装依赖、构建前端、`wails3 build`（windows-latest）。
- `lint.yml`：`golangci-lint` + `pnpm lint`（windows-latest）。
- `release.yml`：`v*` tag 触发；Windows 构建 exe，Ubuntu 构建 APK。

## 常见坑

1. **`app is not initialized`**：service 注册用了零值结构体，见「服务注册」。
2. **`pattern all:frontend/dist: no matching files found`**：`frontend/dist` 被 gitignore，CI 必须先 `pnpm build`。
3. **`gci: File is not properly formatted` 只在 CI 出现**：换行符问题，检查 `.gitattributes`。
4. **bindings 不同步**：改 Go 签名后忘记 `wails3 generate bindings -ts`。
5. **v3.1.0 没有 `-webview2` 构建参数**：直接 `wails3 build`。
6. **前端嵌入了旧版本**：先 `pnpm build` 再 `go build`，或直接用 `wails3 build`。
7. **golangci-lint 与 Go 工具链不匹配**：本机与 CI 使用 v2.15；升级 Go 大版本后先升级 lint。
8. **`@wailsio/runtime` 版本漂移**：不要用 `latest`。
9. **产品元数据不一致**：改 `build/config.yml` 时同步 `build/windows/` 下的清单、NSIS / MSIX 与版本号。
10. **CI 中 `pnpm: not found`**：`pnpm/setup` 只提供 `.cmd` / `.ps1`，go-task 内置 shell 不按 PATHEXT 解析；Taskfile 调用 pnpm 用 `cmd:`。
11. **`wails3 generate icons` 生成 mac 图标失败**：Windows-only 项目加 `-macfilename ""`。
12. **AIDL 未生成**：AGP 8 起 `aidl` 构建特性默认关闭，需在 `app/build.gradle.kts` 设置 `buildFeatures { aidl = true }`。
13. **`Shizuku.newProcess` 不可访问**：13.1.2 起为私有 API，改用 UserService。
14. **`setup-android@v3` 在 Ubuntu runner 失败**：默认要装的 `tools` 包已下架，显式设置 `packages: 'platform-tools'`。
15. **Linux CI 上 `./gradlew` 权限不足**：`gradlew` 的可执行位可能丢失，用 `bash ./gradlew` 或在 git 索引里 `chmod +x`。
16. **`local.properties` 缺失**：Android 构建需要 SDK 路径，本地创建（已 gitignore）或设置 `ANDROID_HOME`。
17. **`migrate.ps1` 中文乱码或解析失败**：Windows PowerShell 5.1 需要 UTF-8 BOM，导出时已强制写入。
18. **小米/澎湃机型 `INSTALL_FAILED_USER_RESTRICTED`**：需在开发者选项开启「USB 安装」，并可能要求登录小米账号；也可把 APK 拷到手机 Download 手动安装。
19. **Shizuku 授权丢失**：权限按 `applicationId` 记录，改 applicationId 等于换了一个应用。
20. **Epic 目标只备份 `game.db` 而漏掉 WAL**：写入前要连同 `-wal` / `-shm` 一起备份；读取时也应带上。
21. **Epic 数据库整体替换**：会丢失 `config`、`backup`、`version` 等数据，必须原地更新 `slot`。
