import {personal} from './account.ts'
import { ref } from 'vue'
import {withStorageLock} from './storageLock'
import { recordAttempt, readAttempts, type Attempt } from './practice'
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
  const saved = JSON.parse(personal().getItem(key) || '[]')
  const valid=saved.filter((g:Goal) => g && typeof g.id === 'string' && hero(g.ally) &&
      (g.enemy === '' || hero(g.enemy)) && topics.includes(g.topic) && typeof g.text === 'string' &&
      (g.source === undefined || g.source === 'review' || g.source === 'manual') &&
      (g.role === undefined || Object.hasOwn(positions,g.role)) &&
      (g.metric === undefined || Object.hasOwn(metricNames,g.metric)) &&
      typeof g.date === 'string' && typeof g.done === 'boolean').map((g:Goal) => ({ ...g, attempts: readAttempts(g.attempts) }))
  if(valid.length!==saved.length)throw Error('Invalid goal list')
  return valid
}

let activeKey=''
export const conflict=ref(false)
function refresh(){
  try{goals.value=loadGoals(activeKey);unsaved.value=false}
  catch{goals.value=[];unsaved.value=true}
}
export function selectTrainingAccount(account:string){
  const id=account.trim().toLowerCase()
  const key=id?guestKey+'.account.'+id:guestKey
  if(activeKey===key)return
  activeKey=key
  trainingAccount.value=id
  conflict.value=false
  refresh()
}
selectTrainingAccount('')
window.addEventListener?.('storage',event=>{
  if(event.key===null || event.key===activeKey)refresh()
})

async function change(update:(latest:Goal[])=>boolean){
  const key=activeKey
  try{
    return await withStorageLock(key,()=>{
      if(key!==activeKey)return false
      const latest=loadGoals(key)
      const ok=update(latest)
      if(ok)personal().setItem(key,JSON.stringify(latest))
      goals.value=latest
      conflict.value=!ok
      unsaved.value=false
      return ok
    })
  }catch{
    if(key===activeKey)unsaved.value=true
    return false
  }
}

export function addGoal(goal:Goal){
  if(goal.role!==undefined && !Object.hasOwn(positions,goal.role))goal={...goal,role:undefined}
  return change(rows=>{
    if(rows.some(g=>g.id===goal.id || (goal.source==='review' && g.source==='review' &&
      !g.done && g.ally===goal.ally && g.role===goal.role && g.metric===goal.metric && g.text===goal.text)))return false
    rows.unshift(goal)
    return true
  })
}

function sameGoal(a:Goal,b:Goal){
  return a.id===b.id && a.ally===b.ally && a.enemy===b.enemy && a.topic===b.topic &&
    a.text===b.text && a.date===b.date && a.done===b.done && a.source===b.source &&
    a.role===b.role && a.metric===b.metric && a.attempts.length===b.attempts.length &&
    a.attempts.every(({at,success},i)=>at===b.attempts[i].at && success===b.attempts[i].success)
}

// Destructive edits are valid only against the revision the player saw.
export function replaceGoal(expected:Goal,next?:Goal){
  return change(rows=>{
    const i=rows.findIndex(g=>g.id===expected.id)
    if(i<0 || !sameGoal(rows[i],expected))return false
    if(next)rows[i]=next
    else rows.splice(i,1)
    return true
  })
}

export function attempt(expected:Goal,success:boolean){
  return change(rows=>{
    const goal=rows.find(g=>g.id===expected.id)
    if(!goal || goal.done || goal.text!==expected.text || goal.ally!==expected.ally ||
      goal.enemy!==expected.enemy || goal.topic!==expected.topic)return false
    goal.attempts=recordAttempt(goal.attempts,success)
    return true
  })
}

export function reminders(ally?:string, enemy?:string) {
  return goals.value.filter(g => !g.done && g.ally === ally && (!g.enemy || g.enemy === enemy))
    .sort((a,b) => Number(!!b.enemy) - Number(!!a.enemy)).slice(0,3)
}
