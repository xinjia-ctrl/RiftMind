import { ref, watch } from 'vue'
import { readAttempts, type Attempt } from './practice'
import { hero } from './data'
import { metricNames, positions, type Metric } from './plan'

export const topics = ['换血', '兵线', '防抓', '团战', '出装', '其他']
export type Goal = {
  id: string; ally: string; enemy: string; topic: string; text: string; date: string; done: boolean; attempts: Attempt[]; source?:'review'|'manual'; role?:string; metric?:Metric
}
const key = 'rm.training.v1'
export const goals = ref<Goal[]>([])
export const unsaved = ref(false)
try {
  const saved = JSON.parse(localStorage.getItem(key) || '[]')
  goals.value = saved.filter((g:Goal) => g && typeof g.id === 'string' && hero(g.ally) &&
    (g.enemy === '' || hero(g.enemy)) && topics.includes(g.topic) && typeof g.text === 'string' &&
    (g.source === undefined || g.source === 'review' || g.source === 'manual') &&
    (g.role === undefined || Object.hasOwn(positions,g.role)) &&
    (g.metric === undefined || Object.hasOwn(metricNames,g.metric)) &&
    typeof g.date === 'string' && typeof g.done === 'boolean').map((g:Goal) => ({ ...g, attempts: readAttempts(g.attempts) }))
} catch {
  unsaved.value = true
}
watch(goals, () => {
  try {
    localStorage.setItem(key, JSON.stringify(goals.value))
    unsaved.value = false
  } catch {
    unsaved.value = true
  }
}, { deep: true })

export function reminders(ally?:string, enemy?:string) {
  return goals.value.filter(g => !g.done && g.ally === ally && (!g.enemy || g.enemy === enemy))
    .sort((a,b) => Number(!!b.enemy) - Number(!!a.enemy)).slice(0,3)
}
