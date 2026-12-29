<script setup lang="ts">
import { computed, ref, nextTick, onUnmounted } from 'vue'
import { addGoal, goals, unsaved } from './training'
import { hero } from './data'

import {priorGames,type Preference} from './recall'
import {practiceMemory} from './memory'
import {metricNames,type Metric} from './plan'
import Debrief from './Debrief.vue'
import Timeline from './Timeline.vue'
import {clock,type Report,type Sample} from './timeline'
import {focusFor,sampleFor,type Game} from './focus'
const props=defineProps<{choice:Preference;samples:Sample[];included?:boolean;game:Game}>()
const past=computed(()=>props.choice==='off'?[]:priorGames(props.samples,props.game))
const memory=computed(()=>practiceMemory(past.value,props.game,props.choice))
const emit=defineEmits<{saveProfile:[sample:Sample]}>()
const sample=computed(()=>report.value && sampleFor(props.game,report.value))
const timeline=ref<InstanceType<typeof Timeline>>()
const body=ref<HTMLElement>()
async function openAt(index?:number){
  expanded.value=true
  await load()
  await nextTick()
  if(index!=null && timeline.value) timeline.value.locate(index)
  else body.value?.scrollIntoView({block:'start'})
}
function saveProfile() {
  if (sample.value) emit('saveProfile',sample.value)
}
const expanded=ref(false)
const loading=ref(false)
const error=ref('')
const report=ref<Report>()
const signed=(n:number|null)=>n==null ? '—' : (n>0 ? '+' : '')+n
const coach=ref<InstanceType<typeof Debrief>>()
const status=ref(0)
const retryAfter=ref(0)
let controller:AbortController|undefined
onUnmounted(()=>controller?.abort())
function toggle() {
  expanded.value=!expanded.value
  if (expanded.value) void load()
}
async function load() {
  if (report.value || loading.value) return
  controller=new AbortController()
  const timer=setTimeout(()=>controller?.abort(),20000)
  status.value=0
  retryAfter.value=0
  loading.value=true
  error.value=''
  try {
    const {id,player,rival}=props.game
    const res=await fetch('/api/v1/riot/review',{method:'POST',headers:{'Content-Type':'application/json'},
      signal:controller.signal,body:JSON.stringify({id,player,rival})})
    status.value=res.status
    retryAfter.value=Number(res.headers.get('Retry-After')) || 0
    const data=await res.json()
    if (res.ok) report.value=data
    else error.value=data.error || '无法读取时间线。'
  } catch { error.value='连接失败，请检查本地服务。' }
  finally { clearTimeout(timer); loading.value=false }
}

async function prepare(signal:AbortSignal) {
  if (loading.value || coach.value?.busy || coach.value?.result) return
  await load()
  if (signal.aborted) return
  if (!report.value) return {status:status.value,retry:retryAfter.value}
  await nextTick()
  if (!signal.aborted) await coach.value?.generate()
}
async function inspect(){
  if(loading.value) return {status:409,retry:0}
  await load()
  if(!report.value) return {status:status.value,retry:retryAfter.value}
}
defineExpose({prepare,inspect,sample,gameId:computed(()=>props.game.id),report,loading,error,openAt})
const focus=computed(()=>sample.value && report.value && focusFor(props.game,report.value))
type Drill={metric?:Metric;action?:string}
function added(drill:Drill) {
  return goals.value.some(g=>!g.done && g.source==='review' && g.ally===props.game.champion &&
    g.role===props.game.role && g.metric===drill.metric && g.text===drill.action)
}
function save(drill:Drill) {
  if (!drill.action || added(drill)) return
  return addGoal({id:crypto.randomUUID(),ally:props.game.champion,enemy:'',topic:'其他',source:'review',role:props.game.role,metric:drill.metric,
    text:drill.action,date:new Date().toLocaleDateString('zh-CN'),done:false,attempts:[]})
}
</script>

<template>
  <div class="review">
    <button :aria-expanded="expanded" @click="toggle">{{ expanded ? '收起复盘 ↑' : '单局复盘 ↓' }}</button>
    <small v-if="!expanded" role="status">{{ loading ? '正在读取时间线…' : error || (coach?.busy ? '正在生成报告…' : coach?.result ? '深度复盘已就绪 · '+coach.result.advice.title : coach?.error ? '报告生成失败，可展开重试' : report ? '时间线已就绪' : '') }}</small>
    <p v-if="expanded && loading" role="status">正在读取对局时间线…</p>
    <p v-else-if="expanded && error" role="alert">{{ error }} <button @click="expanded=false; toggle()">重试</button></p>
    <section ref="body" v-if="report" v-show="expanded">
      <h3>前 15 分钟</h3>
      <div v-if="report.points.length" class="scroll">
        <table>
          <thead><tr><th>时间</th><th>总经济</th><th>经济差</th><th>补刀</th><th>其中野怪</th><th>补刀差</th></tr></thead>
          <tbody><tr v-for="p in report.points" :key="p.seconds">
            <td>{{ clock(p.seconds) }}</td><td>{{ p.gold }}</td><td>{{ signed(p.goldDiff) }}</td>
            <td>{{ p.cs }}</td><td>{{ p.jungle }}</td><td>{{ signed(p.csDiff) }}</td>
          </tr></tbody>
        </table>
        <small>差值为自己减去敌方同位置玩家。仅展示有数据的采样点，— 表示缺少对位数据。</small>
      </div>
      <p v-else>没有可用的 5、10 或 15 分钟采样点。</p>
      <h3>全场阵亡</h3>
      <p>{{ report.deaths.map(clock).join('　') || (game.deaths ? '未找到对应事件' : '本局零阵亡') }}</p>
      <small v-if="game.mapId===11 && !sample">时间线与结算阵亡数不一致，部分事件可能缺失。</small>
      <Timeline ref="timeline" :game="game" :report="report" />
      <button v-if="sample" :disabled="included"
        @click="saveProfile">{{ included?'已加入复盘画像':'加入复盘画像（仅本机）' }}</button>
      <details v-if="sample && memory" class="recall" open>
        <summary>长期记忆 · {{choice==='auto'?'近期表现':'当前手动偏好'}} · 证据{{memory.confidence}}</summary>
        <p v-if="memory.prior">再前三场 → 最近三场，前 10 分钟有阵亡 {{memory.prior.early}} → {{memory.recent.early}} 场。
          <span v-if="memory.delta!=null">平均对位经济差变化 {{memory.delta>0?'+':''}}{{memory.delta}} 金。</span>
        </p>
        <p v-if="memory.metric"><b>下局核对 · {{metricNames[memory.metric]}}</b>　{{memory.action}}</p>
        <p v-else>近期有效记录不足，暂不推荐长期练习。</p>
        <button v-if="memory.action && hero(game.champion)" :disabled="added(memory)" @click="save(memory)">
          {{added(memory)?'已在待练列表':'加入长期练习 ＋'}}
        </button>
        <small v-if="unsaved">目标保存失败，刷新后可能丢失。</small>
        <details>
          <summary>查看依据 · 本局前 {{past.length}} 场</summary>
          <small>只看开局前 90 天内同英雄、同位置、同模式的最近 10 场。每 30 天证据权重减半。自动练习依据最近三场，手动偏好在训练中心设置。</small>
          <p v-for="row in past" :key="row.id">{{new Date(row.started).toLocaleString('zh-CN')}} · {{row.early?'前 10 分钟有阵亡':'前 10 分钟零阵亡'}} · {{row.gap==null?'缺少经济差':row.gap+' 金'}}</p>
        </details>
      </details>
      <Debrief ref="coach" v-if="sample && hero(game.champion)"
        :report="report" :game="game" :samples="past" />
      <div class="personal" v-if="focus?.action">
        <p>{{ focus.title }}</p>
        <p>下局建议 · {{ focus.action }}</p>
        <button v-if="hero(game.champion)" :disabled="added(focus)" @click="save(focus)">{{ added(focus) ? '已在待练列表' : '加入通用待练目标 ＋' }}</button>
        <small v-if="unsaved">浏览器保存失败，刷新后可能丢失。</small>
      </div>
    </section>
  </div>
</template>

<style scoped>
.review{grid-column:1/-1}
.recall{margin:16px 0;padding:14px;background:#e8f1ed;border-radius:8px}
.recall summary{cursor:pointer;color:var(--teal);font-weight:600}
.recall p,.recall details{margin-top:8px;font-size:14px}
button{color:var(--red);font-size:14px}
button:disabled,small{color:var(--quiet)}
section{background:#fff9;padding:12px 16px;margin-top:10px;border:1px solid var(--line)}
h3{font-size:15px;margin:8px 0}
.scroll{overflow-x:auto}
table{width:100%;white-space:nowrap;font-variant-numeric:tabular-nums;border-collapse:collapse}
th,td{text-align:right;border-bottom:1px solid var(--line);padding:6px 10px}
th:first-child,td:first-child{text-align:left}
small{display:block;margin:8px 0}
</style>
