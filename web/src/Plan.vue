<script setup lang="ts">
import {computed,ref} from 'vue'
import {hero} from './data'
import {groups,positions,recommend,track,validPlan,type Plan} from './plan'
import type {Sample} from './timeline'

const props=defineProps<{rows:Sample[];filter:string;storageKey:string}>()
const plan=ref<Plan>()
const error=ref(false)
const choices=computed(()=>groups(props.rows,props.filter))
const selected=ref('')
const groupId=(g:{champion:string;role:string})=>g.champion+'/'+g.role
const label=(g:{champion:string;role:string})=>(hero(g.champion)?.name || g.champion)+' · '+positions[g.role]
const group=computed(()=>choices.value.find(g=>groupId(g)===selected.value) ?? choices.value[0])
const suggestion=computed(()=>group.value && recommend(group.value))
const current=computed(()=>plan.value ?? suggestion.value)
const format=(n:number)=>current.value?.metric==='gold' ? (n>0?'+':'')+n+' 金' : n+'/3 场'
const total=computed(()=>plan.value?.results.reduce((sum,r)=>sum+r.value,0) ?? 0)
const final=computed(()=>plan.value?.metric==='gold'?Math.round(total.value/3):total.value)
const action=computed(()=>{
  const p=current.value
  if (!p) return ''
  if (p.metric==='gold') return p.role==='JUNGLE' ?
    '抓人前先选好下一组野怪，没找到机会就回到刷野路线。' :
    '回城前先看下一波兵线的位置，减少回线时漏掉的兵。'
  return p.role==='JUNGLE' ? '进河道前先看邻近两路线权，队友不能先到就留好退路。' :
    '过河道前确认敌方打野最后出现的位置，没视野时保留位移。'
})
function persist(next?:Plan) {
  try {
    if (next) localStorage.setItem(props.storageKey,JSON.stringify(next))
    else localStorage.removeItem(props.storageKey)
    plan.value=next
    error.value=false
  } catch {error.value=true}
}
function start() {
  if (suggestion.value) persist({...suggestion.value,start:Date.now(),results:[]})
}
function end() {
  if (confirm('清除本轮计划和进度？已加入画像的对局会保留。')) persist()
}
function record(row:Sample) {
  if (!plan.value) return
  const next=track(plan.value,row)
  if (next!==plan.value) persist(next)
}
try {
  const raw=localStorage.getItem(props.storageKey)
  if (raw) {
    const saved=JSON.parse(raw)
    if (validPlan(saved)) {
      plan.value=saved
      for (const row of [...props.rows].reverse()) record(row)
    } else error.value=true
  }
} catch {error.value=true}
defineExpose({record,plan})
</script>

<template>
  <section>
    <strong>三场训练计划</strong>
    <select v-if="!plan && choices.length" :value="groupId(group)" aria-label="训练英雄与位置"
      @change="selected=($event.target as HTMLSelectElement).value">
      <option v-for="g in choices" :key="groupId(g)" :value="groupId(g)">{{ label(g) }} · {{ g.games.length }} 场</option>
    </select>
    <p v-if="error" role="alert">无法读写本机计划，进度可能未保存。<button @click="end">清除计划</button></p>
    <template v-else-if="current">
      <p><b>{{ label(current) }}</b>　{{ current.metric==='gold'?'提高 10 分钟平均经济差':'争取前 10 分钟零阵亡' }}</p>
      <p>训练前最近 3 场{{ current.metric==='gold'?'平均落后 '+(-current.baseline)+' 金':'中有 '+current.baseline+' 场前 10 分钟零阵亡' }}。{{ action }}</p>
      <template v-if="plan">
        <p>已记录 {{ plan.results.length }}/3 场
          <span v-for="r in plan.results" :key="r.id">{{ plan.metric==='gold'?format(r.value):r.value?'零阵亡':'有阵亡' }}</span>
        </p>
        <p v-if="plan.results.length===3" role="status">训练前 {{ format(plan.baseline) }} → 训练后 {{ format(final) }}，{{ final>plan.baseline?'有所提高':final===plan.baseline?'保持不变':'有所下降' }}。样本只有三场，可结合具体对局复盘。</p>
        <small v-else>把开始后新开的同英雄、同位置对局加入画像即可更新。经济训练需要有对位数据。</small>
        <button @click="end">{{ plan.results.length===3?'结束本轮':'取消计划' }}</button>
      </template>
      <button v-else @click="start">开始三场训练</button>
    </template>
    <p v-else>还需加入 {{ 3-(group?.games.length || 0) }} 场同英雄、同位置且有 10 分钟数据的对局，才能生成计划。</p>
  </section>
</template>
<style scoped>
section{margin-top:14px;border-top:1px solid var(--line);padding-top:12px}
select{max-width:100%;font-size:14px;margin:4px 8px}
button{color:var(--red);margin-top:8px;font-weight:600}
small{display:block;color:var(--quiet)}
p{margin-top:6px}
span{display:inline-block;background:var(--paper);margin-left:8px;padding:2px 8px;font-size:13px}
</style>
