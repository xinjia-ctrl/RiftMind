<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {mergeSamples,summarize,type Sample} from './timeline'
import Weekly from './Weekly.vue'
import PersonalCoach from './PersonalCoach.vue'
import Plan from './Plan.vue'
import {metricNames,positions} from './plan'
import {hero} from './data'
const props=defineProps<{account:string;queue:number}>()
const key=computed(()=>'rm.profile.v1.'+props.account.trim().toLowerCase())
const plan=ref<InstanceType<typeof Plan>>()
const planKey=computed(()=>'rm.plan.v1.'+props.account.trim().toLowerCase())
const rows=ref<Sample[]>([])
const error=ref(false)
const filter=ref('')
const scoped=computed(()=>rows.value.filter(r=>!props.queue || r.queue===props.queue))
const reminders=computed(()=>scoped.value.filter(r=>r.reminder && (!filter.value || r.champion===filter.value)))
function dismiss(id:string){
  update(rows.value.map(r=>r.id===id ? {...r,reminder:undefined,reminderMetric:undefined} : r))
}
const stats=computed(()=>summarize(scoped.value.filter(r=>!filter.value || r.champion===filter.value)))
watch(key,()=>{
  filter.value=''
  rows.value=[]
  error.value=false
  try {
    const saved=JSON.parse(localStorage.getItem(key.value)||'[]')
    if (!Array.isArray(saved) || saved.some(r=>!r || typeof r.champion!=='string' || (r.reminder!==undefined && typeof r.reminder!=='string') ||
      (r.reminderMetric!==undefined && !Object.hasOwn(metricNames,r.reminderMetric)) ||
      (r.hasTen!==undefined && typeof r.hasTen!=='boolean') || typeof r.id!=='string' || typeof r.early!=='boolean' || !Number.isFinite(r.started) ||
      !Number.isInteger(r.multi) || !(r.gap===null || Number.isFinite(r.gap)))) throw Error()
    rows.value=saved
  } catch {error.value=true}
},{immediate:true})
function update(next:Sample[]) {
  try {
    if (next.length) localStorage.setItem(key.value,JSON.stringify(next))
    else localStorage.removeItem(key.value)
    rows.value=next
    if (!next.some(r=>r.champion===filter.value)) filter.value=''
    error.value=false
  } catch {error.value=true}
}
function clear() {
  if (confirm('清除本账号的复盘画像、三场计划和训练历史？手动训练目标会保留。')) {
    try { localStorage.removeItem(planKey.value); localStorage.removeItem(planKey.value+'.history') } catch { error.value=true; return }
    update([])
  }
}
function add(sample:Sample) {
  if (error.value) return false
  const next=mergeSamples(rows.value,sample)
  if(!next.some(r=>r.id===sample.id)) return false
  update(next)
  if (error.value) return false
  plan.value?.record(sample)
  return true
}
function showMatch(champion:string,role:string){
  if(!scoped.value.some(g=>g.champion===champion))return
  filter.value=champion
  plan.value?.selectRole(champion,role)
}
defineExpose({add,rows,error,showMatch,active:computed(()=>plan.value?.plan)})
</script>
<template>
  <aside v-if="rows.length || error">
    <strong>我的复盘画像</strong>
    <select v-model="filter" aria-label="按英雄查看画像">
      <option value="">全部英雄</option>
      <option v-for="id in new Set(scoped.map(r=>r.champion))" :key="id" :value="id">{{ hero(id)?.name || id }}</option>
    </select>
    <button @click="clear">清除本账号画像</button>
    <p v-if="error" role="alert">本地记录读写失败，暂时无法加入画像。</p>
    <p v-else>已选 {{ stats.count }} 场中，{{ stats.early }} 场在 10 分钟前阵亡，{{ stats.multi }} 场有多人参与击杀你。
      <template v-if="stats.gap!=null">10 分钟平均经济差 {{ stats.gap>0?'+':'' }}{{ stats.gap }} 金（{{ stats.compared }} 场有对位数据）。</template>
    </p>
    <small>本机按账号保留最近 50 场保存的对局，当前统计{{ queue===420?'单双排':queue===440?'灵活排位':'所有模式' }}。多人参与指击杀者和助攻者合计至少两名敌方英雄。</small>
    <div v-if="reminders.length && !error" class="reminders">
      <details :open="reminders.length<=3">
        <summary>下局提醒 · {{reminders.length}}</summary>
        <div v-for="r in reminders" :key="r.id">
          <b>{{hero(r.champion)?.name||r.champion}} · {{positions[r.role]||'位置未知'}}</b>
          <small>　{{new Date(r.started).toLocaleDateString('zh-CN')}}</small>
          <button @click="dismiss(r.id)">移除提醒</button>
          <p>{{r.reminder}}</p>
          <small v-if="r.reminderMetric">核对指标 · {{metricNames[r.reminderMetric]}}</small>
        </div>
      </details>
    </div>
    <Plan v-if="!error" :key="planKey" ref="plan" :queue="queue" :rows="scoped" :filter="filter" :storage-key="planKey" />
    <details v-if="!error">
      <summary>训练周报与长期表现</summary>
      <Weekly :rows="scoped" :filter="filter" />
      <PersonalCoach :key="key" :rows="scoped" :filter="filter" />
    </details>
  </aside>
  <aside v-else>
    <strong>复盘记忆 · 仅本机</strong>
    <p>在赛后复盘中保存一条下局提醒，或批量加入最近的峡谷对局。积累三场同英雄、同位置的有效记录后，就能开始训练。</p>
    <small>请选有 10 分钟采样、位置明确且阵亡记录完整的对局。加入画像只保存在本机，点击云端分析才会发送摘要。</small>
  </aside>
</template>
<style scoped>
summary{cursor:pointer;color:var(--red);margin-top:16px}
aside{border:1px solid var(--line);padding:20px;background:#fffc;border-radius:12px;margin:16px 0}
aside>p{margin:8px 0}
.reminders{margin:16px 0;padding:14px 18px;color:var(--teal);background:#e8f1ed;border-radius:8px}
.reminders summary{margin:0;font-weight:600;color:var(--teal)}.reminders div{margin:8px 0;font-size:14px}.reminders p{color:var(--ink)}
select,button{font-size:13px;margin-left:12px}
small,button{color:var(--quiet)}
</style>
