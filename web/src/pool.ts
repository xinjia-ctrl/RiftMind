import {personal} from './account.ts'
import { reactive, ref, watch } from 'vue'
import { catalog } from './data'

const key = 'rm.pool.v1'
export const ranks = ['主力', '备选', '练习中']
export const focuses = ['开局', '三级后', '六级后', '撤退信号']
type Member = { id: string; rank: number; note: string }
type Profile = { lane: number; focus: number; members: Member[] }
const validIndex = (n: unknown, count: number): n is number =>
  typeof n === 'number' && Number.isInteger(n) && n >= 0 && n < count

export function loadProfile(raw: string): Profile {
  const result: Profile = { lane: 0, focus: 0, members: [] }
  const value = JSON.parse(raw)
  if (validIndex(value?.lane, 6)) result.lane = value.lane
  if (validIndex(value?.focus, focuses.length)) result.focus = value.focus
  const known = new Set(catalog.value.heroes.map((h) => h.id))
  if (Array.isArray(value?.members)) {
    for (const m of value.members) {
      if (!known.delete(m?.id)) continue
      result.members.push({
        id: m.id,
        rank: validIndex(m.rank, ranks.length) ? m.rank : 1,
        note: typeof m.note === 'string' ? m.note.slice(0, 120) : '',
      })
    }
  }
  return result
}

export const poolError = ref(false)
export const pool = reactive<Profile>({ lane: 0, focus: 0, members: [] })
try {
  Object.assign(pool, loadProfile(personal().getItem(key) || '{}'))
} catch {
  poolError.value = true
}
watch(pool, () => {
  try {
    personal().setItem(key, JSON.stringify(pool))
    poolError.value = false
  } catch {
    poolError.value = true
  }
})
export const member = (id: string) => pool.members.find((m) => m.id === id)
export function addHero(id: string) {
  if (!member(id)) pool.members.push({ id, rank: 1, note: '' })
}
export function removeHero(id: string) {
  const entry = member(id)
  if (entry && (!entry.note || window.confirm('移除英雄也会删除个人笔记，确定移除？'))) {
    pool.members = pool.members.filter((m) => m.id !== id)
  }
}
