<script lang="ts" setup>
import { computed, onMounted, ref } from 'vue'

import AndroidPanel from './components/AndroidPanel.vue'
import EpicPanel from './components/EpicPanel.vue'
import MigratePanel from './components/MigratePanel.vue'
import SlotTable from './components/SlotTable.vue'
import SteamPanel from './components/SteamPanel.vue'
import TaskPicker from './components/TaskPicker.vue'

import { TASKS, type Direction } from './flow'

import {
  AutoFetchAndroidDB,
  CheckWifiUpload,
  PickAndroidDBManually,
  ReadAndroidSlots,
  StartWifiServer,
  StopWifiServer,
} from '../bindings/demonicmahjong-slot-migrate/internal/android/service'
import {
  Detect,
  PickRemoteManually,
  ReadSteamSlots,
} from '../bindings/demonicmahjong-slot-migrate/internal/steam/service'
import {
  Detect as DetectEpic,
  Migrate as MigrateEpic,
} from '../bindings/demonicmahjong-slot-migrate/internal/epic/service'
import { Migrate } from '../bindings/demonicmahjong-slot-migrate/internal/migrate/service'

import type {
  Result,
  SlotSelection,
} from '../bindings/demonicmahjong-slot-migrate/internal/migrate'
import type { Info } from '../bindings/demonicmahjong-slot-migrate/internal/steam'
import type { SlotRow } from '../bindings/demonicmahjong-slot-migrate/internal/android'

const steamInfo = ref<Info | null>(null)
const selectedRemote = ref('')
const epicPath = ref('')
const epicExists = ref(false)
const epicLoaded = ref(false)
const direction = ref<Direction | null>(null)
const current = computed(() => (direction.value ? TASKS[direction.value] : null))
const sourceStore = computed(() => current.value?.source)
const targetStore = computed(() => current.value?.target)
const dbPaths = ref<string[]>([])
const slots = ref<SlotRow[]>([])
const selectedKeys = ref<Set<string>>(new Set())
const results = ref<Result[]>([])

const busy = ref(false)
const steamError = ref('')
const androidError = ref('')
const androidStatus = ref('')

// Wi-Fi transfer state
const wifiUrl = ref('')
const wifiLocalUrl = ref('')
const wifiAllUrls = ref<string[]>([])
const wifiActive = ref(false)
const wifiWaiting = ref(false)
const wifiError = ref('')
const wifiStatus = ref('')
const wifiDebugInfo = ref('')
const wifiFirewallCmd = ref('')

const canMigrate = computed(() => {
  if (selectedKeys.value.size === 0) return false
  if (targetStore.value === 'epic') return epicExists.value
  return selectedRemote.value !== ''
})

// Build a stable composite key for a slot row so rows from different game.db
// files with the same SQLite rowid do not collide.
function slotKey(r: SlotRow): string {
  return r.sourceDb + '::' + r.id
}

// Map an on-device source path to a human-readable install type label.
function sourceLabel(sourcePath: string): string {
  if (sourcePath.includes('com.taptap')) return 'TapTap 启动'
  return '独立安装包'
}

onMounted(() => {
  void detectSteam()
  void detectEpic()
})

async function detectSteam() {
  busy.value = true
  steamError.value = ''
  try {
    const resp = await Detect({})
    const info = resp?.info ?? null
    steamInfo.value = info
    if (info?.users && info.users.length === 1) {
      selectedRemote.value = info.users[0].remotePath
    }
  } catch (e: any) {
    steamError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

async function pickRemote() {
  busy.value = true
  steamError.value = ''
  try {
    const resp = await PickRemoteManually({})
    const dir = resp?.path ?? ''
    if (dir) selectedRemote.value = dir
  } catch (e: any) {
    steamError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

async function detectEpic() {
  try {
    const resp = await DetectEpic({})
    epicPath.value = resp?.path ?? ''
    epicExists.value = resp?.exists ?? false
  } catch {
    epicPath.value = ''
    epicExists.value = false
  }
}

function selectDirection(next: Direction) {
  direction.value = next
  results.value = []
  clearLoadedFiles()
}

function backHome() {
  direction.value = null
  results.value = []
  clearLoadedFiles()
}

// Loads Slot0/1/2.json from the selected Steam remote directory into the slot
// table so they can be migrated to Epic (or re-written to Steam).
async function loadSteamSlots() {
  if (!selectedRemote.value) return
  clearLoadedFiles()
  busy.value = true
  androidError.value = ''
  try {
    const resp = await ReadSteamSlots({ remotePath: selectedRemote.value })
    const rows = resp?.rows ?? []
    slots.value = rows.map((r) => ({
      id: r.slotIndex,
      slotIndex: r.slotIndex,
      userAccount: '',
      jsonString: r.jsonString,
      jsonSize: r.jsonSize,
      jsonPreview: r.jsonPreview,
      sourceDb: 'Steam',
    }))
    dbPaths.value = [selectedRemote.value]
    androidStatus.value = rows.length
      ? `已从 Steam 读取 ${rows.length} 个档位。`
      : 'Steam 存档目录里没有 Slot0/1/2.json。'
  } catch (e: any) {
    androidError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

// Reads the Epic save database through the existing Android slot reader:
// both stores use the same `slot` table schema.
async function loadEpicSlots() {
  if (!epicPath.value) return
  clearLoadedFiles()
  busy.value = true
  androidError.value = ''
  try {
    const resp = await ReadAndroidSlots({ dbPath: epicPath.value })
    const rows = resp?.rows ?? []
    slots.value = rows.map((r) => ({ ...r, sourceDb: 'Epic' }))
    dbPaths.value = [epicPath.value]
    epicLoaded.value = true
    androidStatus.value = `已从 Epic 读取 ${rows.length} 个档位。`
  } catch (e: any) {
    androidError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

async function autoFetch() {
  await clearWifiState()
  clearLoadedFiles()
  busy.value = true
  androidError.value = ''
  androidStatus.value = '正在连接设备并拉取 game.db…'
  try {
    const resp = await AutoFetchAndroidDB({})
    const files = resp?.files ?? []
    if (files.length) {
      dbPaths.value = files.map((f) => f.path)
      androidStatus.value = `已获取 ${files.length} 个存档文件。`
      await readSlots(files)
    }
  } catch (e: any) {
    androidError.value = String(e?.message ?? e)
    androidStatus.value = ''
  } finally {
    busy.value = false
  }
}

async function pickAndroidDB() {
  await clearWifiState()
  clearLoadedFiles()
  busy.value = true
  androidError.value = ''
  androidStatus.value = ''
  try {
    const resp = await PickAndroidDBManually({})
    const paths = resp?.paths ?? []
    if (paths.length) {
      dbPaths.value = paths
      await readSlots(paths.map((p) => ({ path: p })))
    }
  } catch (e: any) {
    androidError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

// readSlots reads slot rows from one or more game.db files. Each file may
// carry a sourcePath so rows can be labeled with the install type
// ("独立安装" / "TapTap 安装"). Without sourcePath the raw path is used.
async function readSlots(files: { path: string; sourcePath?: string }[]) {
  slots.value = []
  selectedKeys.value = new Set()
  results.value = []

  const allRows: SlotRow[] = []
  for (const f of files) {
    try {
      const resp = await ReadAndroidSlots({ dbPath: f.path })
      const rows = resp?.rows ?? []
      if (f.sourcePath) {
        for (const r of rows) r.sourceDb = sourceLabel(f.sourcePath)
      }
      allRows.push(...rows)
    } catch (e: any) {
      androidError.value = `读取 ${f.path} 失败：${String(e?.message ?? e)}`
    }
  }
  slots.value = allRows
}

function toggleSlot(key: string) {
  const next = new Set(selectedKeys.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  selectedKeys.value = next
}

function toggleAll(on: boolean) {
  selectedKeys.value = on ? new Set(slots.value.map(slotKey)) : new Set()
}

async function doMigrate() {
  busy.value = true
  results.value = []
  try {
    const selections: SlotSelection[] = slots.value
      .filter((r) => selectedKeys.value.has(slotKey(r)))
      .map((r) => ({
        id: r.id,
        slotIndex: r.slotIndex,
        jsonString: r.jsonString,
      }))

    if (targetStore.value === 'epic') {
      const resp = await MigrateEpic({ selections })
      results.value = resp?.results ?? []
    } else {
      const resp = await Migrate({ remotePath: selectedRemote.value, selections })
      results.value = resp?.results ?? []
    }
  } catch (e: any) {
    androidError.value = String(e?.message ?? e)
  } finally {
    busy.value = false
  }
}

// Poll timer reference for cleanup
let wifiPollTimer: ReturnType<typeof setInterval> | null = null
let wifiPollTimeout: ReturnType<typeof setTimeout> | null = null

function stopWifiPolling() {
  if (wifiPollTimer) {
    clearInterval(wifiPollTimer)
    wifiPollTimer = null
  }
  if (wifiPollTimeout) {
    clearTimeout(wifiPollTimeout)
    wifiPollTimeout = null
  }
}

// Clear all Wi-Fi state and stop server if running
async function clearWifiState() {
  if (wifiActive.value) {
    stopWifiPolling()
    try {
      await StopWifiServer({})
    } catch {
      // Ignore errors when stopping
    }
  }
  wifiActive.value = false
  wifiUrl.value = ''
  wifiLocalUrl.value = ''
  wifiAllUrls.value = []
  wifiWaiting.value = false
  wifiError.value = ''
  wifiStatus.value = ''
  wifiDebugInfo.value = ''
  wifiFirewallCmd.value = ''
}

// Clear loaded file paths and slot rows so stale data does not linger when
// the user switches acquisition methods.
function clearLoadedFiles() {
  dbPaths.value = []
  slots.value = []
  selectedKeys.value = new Set()
  results.value = []
  androidStatus.value = ''
  androidError.value = ''
  epicLoaded.value = false
}

async function toggleWifi() {
  if (wifiActive.value) {
    // Stop Wi-Fi server
    stopWifiPolling()
    try {
      await StopWifiServer({})
    } catch (e: any) {
      wifiError.value = String(e?.message ?? e)
    }
    wifiActive.value = false
    wifiUrl.value = ''
    wifiLocalUrl.value = ''
    wifiAllUrls.value = []
    wifiWaiting.value = false
    wifiError.value = ''
    wifiDebugInfo.value = ''
    wifiFirewallCmd.value = ''
  } else {
    // Start Wi-Fi server
    clearLoadedFiles()
    busy.value = true
    wifiError.value = ''
    wifiStatus.value = '正在启动 Wi-Fi 服务器…'
    try {
      const resp = await StartWifiServer({})
      const result = resp?.result ?? null
      if (!result) {
        wifiError.value = '启动 Wi-Fi 服务器失败：返回结果为空'
        wifiStatus.value = ''
        return
      }

      wifiUrl.value = result.url
      wifiLocalUrl.value = result.localUrl
      wifiAllUrls.value = result.allUrls || []
      wifiDebugInfo.value = result.debugInfo
      wifiFirewallCmd.value = result.firewallCmd || ''
      wifiActive.value = true
      wifiWaiting.value = true
      wifiStatus.value = '等待手机上传存档文件…'
      // Poll for upload completion
      pollWifiUpload(result.token)
    } catch (e: any) {
      wifiError.value = String(e?.message ?? e)
      wifiStatus.value = ''
    } finally {
      busy.value = false
    }
  }
}

function pollWifiUpload(token: string) {
  // Clear any existing polling
  stopWifiPolling()

  // Poll every 2 seconds for file upload completion
  wifiPollTimer = setInterval(async () => {
    try {
      const resp = await CheckWifiUpload({ token })
      const path = resp?.path ?? ''
      if (path) {
        // File uploaded successfully
        stopWifiPolling()
        wifiWaiting.value = false
        wifiActive.value = false
        wifiUrl.value = ''
        wifiLocalUrl.value = ''
        wifiStatus.value = ''
        dbPaths.value = [path]
        androidStatus.value = 'Wi-Fi 上传成功，已加载存档文件。'
        await readSlots([{ path }])
      }
    } catch {
      // Still waiting, ignore errors
    }
  }, 2000)

  // Timeout after 10 minutes
  wifiPollTimeout = setTimeout(
    () => {
      stopWifiPolling()
      if (wifiActive.value && wifiWaiting.value) {
        wifiWaiting.value = false
        wifiStatus.value = '等待超时，请重新启动 Wi-Fi 传输。'
        wifiError.value = '上传超时（10 分钟）'
      }
    },
    10 * 60 * 1000,
  )
}
</script>

<template>
  <div class="app">
    <header class="app-header">
      <button v-if="direction" class="btn btn-ghost btn-sm back-btn" @click="backHome">
        ← 返回
      </button>
      <h1>{{ current ? current.title : '我在地府打麻将 · 存档迁移' }}</h1>
      <p class="subtitle">
        {{ current ? current.desc : '在安卓 / Steam / Epic 之间搬运存档' }}
      </p>
    </header>

    <main v-if="!direction" class="app-main">
      <TaskPicker @select="selectDirection" />
    </main>

    <main v-else class="app-main">
      <SteamPanel
        v-if="sourceStore === 'steam'"
        mode="source"
        :info="steamInfo"
        :selected-remote="selectedRemote"
        :busy="busy"
        :error="steamError"
        @detect="detectSteam"
        @pick="pickRemote"
        @load="loadSteamSlots"
        @select="(r: string) => (selectedRemote = r)"
      />
      <AndroidPanel
        v-else-if="sourceStore === 'android'"
        :db-paths="dbPaths"
        :busy="busy"
        :status="androidStatus"
        :error="androidError"
        :wifi-url="wifiUrl"
        :wifi-local-url="wifiLocalUrl"
        :wifi-all-urls="wifiAllUrls"
        :wifi-active="wifiActive"
        :wifi-waiting="wifiWaiting"
        :wifi-error="wifiError"
        :wifi-status="wifiStatus"
        :wifi-debug-info="wifiDebugInfo"
        :wifi-firewall-cmd="wifiFirewallCmd"
        @auto="autoFetch"
        @pick="pickAndroidDB"
        @wifi="toggleWifi"
      />
      <EpicPanel
        v-else-if="sourceStore === 'epic'"
        mode="source"
        :path="epicPath"
        :exists="epicExists"
        :busy="busy"
        :slot-count="epicLoaded ? slots.length : undefined"
        @detect="detectEpic"
        @read="loadEpicSlots"
      />

      <SteamPanel
        v-if="targetStore === 'steam'"
        mode="target"
        :info="steamInfo"
        :selected-remote="selectedRemote"
        :busy="busy"
        :error="steamError"
        @detect="detectSteam"
        @pick="pickRemote"
        @select="(r: string) => (selectedRemote = r)"
      />
      <EpicPanel
        v-else-if="targetStore === 'epic'"
        mode="target"
        :path="epicPath"
        :exists="epicExists"
        :busy="busy"
        @detect="detectEpic"
        @read="loadEpicSlots"
      />

      <p v-if="sourceStore !== 'android' && androidError" class="error">{{ androidError }}</p>
      <p v-else-if="sourceStore !== 'android' && androidStatus" class="hint">
        {{ androidStatus }}
      </p>

      <SlotTable
        :rows="slots"
        :selected-keys="selectedKeys"
        :busy="busy"
        @toggle="toggleSlot"
        @toggle-all="toggleAll"
      />
      <MigratePanel
        :results="results"
        :busy="busy"
        :can-migrate="canMigrate"
        @migrate="doMigrate"
      />
    </main>
  </div>
</template>
