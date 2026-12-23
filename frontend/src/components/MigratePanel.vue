<script lang="ts" setup>
import { computed } from 'vue'
import type { Result } from '../../bindings/demonicmahjong-slot-migrate/internal/migrate'

const props = defineProps<{
  results: Result[]
  busy: boolean
  canMigrate: boolean
}>()

const emit = defineEmits<{
  (_e: 'migrate'): void
}>()

const summary = computed(() => {
  const ok = props.results.filter((r) => r.success).length
  const fail = props.results.length - ok
  return { ok, fail, total: props.results.length }
})

// A single migration can write several slots from one source database, and
// those rows share one backup file. Deduplicate so the UI does not imply that
// every slot produced its own backup.
const backups = computed(() => {
  const seen = new Set<string>()
  const out: string[] = []
  for (const r of props.results) {
    if (r.backupFile && !seen.has(r.backupFile)) {
      seen.add(r.backupFile)
      out.push(r.backupFile)
    }
  }
  return out
})
</script>

<template>
  <section class="panel">
    <header class="panel-header">
      <h2>迁移</h2>
    </header>
    <div class="panel-body">
      <div class="row">
        <button
          class="btn btn-primary"
          :disabled="props.busy || !props.canMigrate"
          @click="emit('migrate')"
        >
          开始迁移
        </button>
        <span v-if="props.results.length" class="hint">
          成功 {{ summary.ok }} / 失败 {{ summary.fail }} / 共 {{ summary.total }}
        </span>
      </div>
      <ul v-if="props.results.length" class="result-log">
        <li v-for="r in props.results" :key="r.id" :class="r.success ? 'ok' : 'fail'">
          <span class="badge">{{ r.success ? 'OK' : 'FAIL' }}</span>
          Slot{{ r.slotIndex }} →
          <code>{{ r.targetFile }}</code>
          <span v-if="r.error" class="error">{{ r.error }}</span>
        </li>
      </ul>
      <div v-if="backups.length" class="backup-list">
        <span class="label">备份文件：</span>
        <code v-for="b in backups" :key="b" class="path">{{ b }}</code>
      </div>
    </div>
  </section>
</template>
