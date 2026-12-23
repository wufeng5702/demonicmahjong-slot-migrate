<script lang="ts" setup>
import { TASKS, type Direction } from '../flow'

const emit = defineEmits<{
  (_e: 'select', _direction: Direction): void
}>()

const directions: Direction[] = ['android-steam', 'steam-epic', 'epic-steam']
</script>

<template>
  <div class="task-picker">
    <div class="task-grid">
      <button v-for="d in directions" :key="d" class="task-card" @click="emit('select', d)">
        <span class="task-kicker">{{ TASKS[d].title }}</span>
        <span class="task-desc">{{ TASKS[d].desc }}</span>
        <span class="task-go">开始 →</span>
      </button>
    </div>

    <details class="manual-guide">
      <summary>Epic ↔ 手机（手动操作说明）</summary>
      <div class="guide-body">
        <h3>Epic → 手机</h3>
        <ol>
          <li>退出游戏，先备份手机上的 <code>game.db</code>。</li>
          <li>
            把电脑上的 <code>game.db</code> 覆盖到手机：
            <code>/sdcard/Android/data/com.itaotuo.wodima/files/game.db</code>
            （TapTap 用户路径为
            <code>.../tap_sandbox_sd/0/Android/data/com.itaotuo.wodima/files/game.db</code>）
          </li>
          <li>重新打开游戏。</li>
        </ol>

        <h3>手机 → Epic</h3>
        <ol>
          <li>退出游戏和 Epic，先备份电脑上的 <code>game.db</code>。</li>
          <li>
            把手机的 <code>game.db</code> 覆盖到：
            <code
              >%USERPROFILE%\AppData\LocalLow\Boxed Lightning Games\Demonic Mahjong\game.db</code
            >
          </li>
          <li>重新打开游戏。</li>
        </ol>

        <p class="hint">
          提示：Android 11+ 的文件管理器无法直接进入 Android/data，可以先用「手机 →
          Steam」把手机存档取到电脑。
        </p>
      </div>
    </details>
  </div>
</template>
