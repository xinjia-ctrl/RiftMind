<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {mergeSamples,summarize,type Sample} from './timeline'
import Weekly from './Weekly.vue'
import PersonalCoach from './PersonalCoach.vue'
import Plan from './Plan.vue'
import {hero} from './data'
const props=defineProps<{account:string;queue:number}>()
const key=computed(()=>'rm.profile.v1.'+props.account.trim().toLowerCase())
const plan=ref<InstanceType<typeof Plan>>()
const planKey=computed(()=>'rm.plan.v1.'+props.account.trim().toLowerCase())
const rows=ref<Sample[]>([])
const error=ref(false)
const filter=ref('')
const scoped=computed(()=>rows.value.filter(r=>!props.queue || r.queue===props.queue))
const stats=computed(()=>summarize(scoped.value.filter(r=>!filter.value || r.champion===filter.value)))
watch(key,()=>{
  filter.value=''
  rows.value=[]
  error.value=false
  try {
    const saved=JSON.parse(localStorage.getItem(key.value)||'[]')
    if (!Array.isArray(saved) || saved.some(r=>!r || typeof r.champion!=='string' ||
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
  if (error.value) return
  update(mergeSamples(rows.value,sample))
  if (!error.value) plan.value?.record(sample)
}
defineExpose({add,rows,active:computed(()=>plan.value?.plan)})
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
    <Plan v-if="!error" :key="planKey" ref="plan" :queue="queue" :rows="scoped" :filter="filter" :storage-key="planKey" />
    <details v-if="!error">
      <summary>训练周报与长期表现</summary>
      <Weekly :rows="scoped" :filter="filter" />
      <PersonalCoach :key="key" :rows="scoped" :filter="filter" />
    </details>
  </aside>
  <aside v-else>
    <strong>复盘记忆 · 仅本机</strong>
    <p>智能复盘读取时间线后，点击「记住」即可积累长期表现。也可展开下方「单局复盘」并点击「加入复盘画像」。</p>
    <small>请选有 10 分钟采样、位置明确且阵亡记录完整的对局。加入画像只保存在本机，点击云端分析才会发送摘要。</small>
  </aside>
</template>
<style scoped>
summary{cursor:pointer;color:var(--red);margin-top:16px}
aside{border-left:3px solid var(--red);padding:12px 16px;background:#fff9;margin:16px 0}
select,button{font-size:13px;margin-left:12px}
small,button{color:var(--quiet)}
</style>
