<script lang="ts" setup>
const props = defineProps<{
  path: string
  exists: boolean
  busy: boolean
  mode: 'source' | 'target'
  slotCount?: number
}>()

const emit = defineEmits<{
  (_e: 'detect'): void
  (_e: 'read'): void
}>()
</script>

<template>
  <section class="panel">
    <header class="panel-header">
      <h2>{{ props.mode === 'source' ? '来源：Epic 存档' : '目标：Epic 存档' }}</h2>
      <button class="btn btn-sm" :disabled="props.busy" @click="emit('detect')">重新检测</button>
    </header>
    <div class="panel-body">
      <div class="row">
        <span class="label">存档文件：</span>
        <code class="path">{{ props.path || '未检测到' }}</code>
      </div>

      <p v-if="!props.exists" class="warn">未找到 Epic 存档，请先运行一次 Epic 版游戏。</p>
      <template v-else>
        <p v-if="props.mode === 'target'" class="warn">
          请先完全退出游戏和 Epic；迁移前会自动备份 game.db。
        </p>
        <div v-if="props.mode === 'source'" class="row">
          <button class="btn btn-sm" :disabled="props.busy" @click="emit('read')">
            读取 Epic 档位
          </button>
          <span v-if="props.slotCount !== undefined" class="hint">
            已读取 {{ props.slotCount }} 个档位
          </span>
        </div>
      </template>
    </div>
  </section>
</template>
