import { ref, watch } from 'vue'
import { readAttempts, type Attempt } from './practice'
import { hero } from './data'
import { metricNames, positions, type Metric } from './plan'

export const topics = ['换血', '兵线', '防抓', '团战', '出装', '其他']
export type Goal = {
  id: string; ally: string; enemy: string; topic: string; text: string; date: string; done: boolean; attempts: Attempt[]; source?:'review'|'manual'; role?:string; metric?:Metric
}
// Keep the old shared list in guest mode. Its owner cannot be inferred.
export const trainingAccount = ref('')
const guestKey = 'rm.training.v1'
export const goals = ref<Goal[]>([])
export const unsaved = ref(false)
function loadGoals(key:string):Goal[] {
  try {
    const saved = JSON.parse(localStorage.getItem(key) || '[]')
    return saved.filter((g:Goal) => g && typeof g.id === 'string' && hero(g.ally) &&
      (g.enemy === '' || hero(g.enemy)) && topics.includes(g.topic) && typeof g.text === 'string' &&
      (g.source === undefined || g.source === 'review' || g.source === 'manual') &&
      (g.role === undefined || Object.hasOwn(positions,g.role)) &&
      (g.metric === undefined || Object.hasOwn(metricNames,g.metric)) &&
      typeof g.date === 'string' && typeof g.done === 'boolean').map((g:Goal) => ({ ...g, attempts: readAttempts(g.attempts) }))
  } catch {
    unsaved.value = true
    return []
  }
}

let activeKey = ''
let stopSaving: (()=>void) | undefined
export function selectTrainingAccount(account:string) {
  const id = account.trim().toLowerCase()
  const key = id ? guestKey + '.account.' + id : guestKey
  if (activeKey === key) return
  stopSaving?.()
  activeKey = key
  trainingAccount.value = id
  unsaved.value = false
  goals.value = loadGoals(key)
  // Stop the old watcher before replacing the array. Never save a switch as an edit.
  stopSaving = watch(goals, rows => {
    try {
      localStorage.setItem(key, JSON.stringify(rows))
      unsaved.value = false
    } catch {
      unsaved.value = true
    }
  }, {deep:true, flush:'sync'})
}
selectTrainingAccount('')

export function reminders(ally?:string, enemy?:string) {
  return goals.value.filter(g => !g.done && g.ally === ally && (!g.enemy || g.enemy === enemy))
    .sort((a,b) => Number(!!b.enemy) - Number(!!a.enemy)).slice(0,3)
}
