export type Direction = 'android-steam' | 'steam-epic' | 'epic-steam'

export type Store = 'android' | 'steam' | 'epic'

export interface TaskDef {
  title: string
  desc: string
  source: Store
  target: Store
}

export const TASKS: Record<Direction, TaskDef> = {
  'android-steam': {
    title: '手机 → Steam',
    desc: '从手机读取 game.db，写入 Steam 云存档目录',
    source: 'android',
    target: 'steam',
  },
  'steam-epic': {
    title: 'Steam → Epic',
    desc: '读取 Steam 的 Slot*.json，写入 Epic 的 game.db',
    source: 'steam',
    target: 'epic',
  },
  'epic-steam': {
    title: 'Epic → Steam',
    desc: '从 Epic 的 game.db 读取档位，写入 Steam 云存档目录',
    source: 'epic',
    target: 'steam',
  },
}
