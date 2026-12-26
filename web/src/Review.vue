<script setup lang="ts">
import { computed, ref, nextTick, onUnmounted } from 'vue'
import { goals, unsaved } from './training'
import { hero } from './data'

import Debrief from './Debrief.vue'
import Timeline from './Timeline.vue'
import {clock,enemyParticipants,participation,resources,type Report,type Roster,type Sample} from './timeline'
const props = defineProps<{samples:Sample[];included?:boolean;game:{queue:number;kills:number;assists:number;seconds:number;started:number;mapId:number; roster:Roster; id:string; player:number; rival:number; champion:string; opponent:string; role:string; deaths:number}}>()
const emit=defineEmits<{saveProfile:[sample:Sample]}>()
const sample=computed<Sample|undefined>(()=>{
  const r=report.value
  if (!r || props.game.mapId!==11 || r.deaths.length!==props.game.deaths) return
  const {id,started,champion,role,roster,player}=props.game
  const multi=r.events.filter(e=>e.kind==='DEATH' &&
    enemyParticipants(e,player,roster).length>=2).length
  const ten=r.points.find(p=>p.seconds>=600 && p.seconds<660)
  return {hasTen:!!ten,id,started,champion,role,multi,early:r.deaths.some(t=>t<600),
    gap:ten?.goldDiff ?? null,csDiff:ten?.csDiff??null,queue:props.game.queue,
    kp:participation(props.game),...resources(r,player,roster)}
})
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
defineExpose({prepare,inspect,sample,gameId:computed(()=>props.game.id)})
const focus=computed(()=>{
  const first=report.value?.deaths[0]
  const jungle=props.game.role==='JUNGLE'
  if (first!=null && first<600) return {
    reason:'首次阵亡在 '+clock(first)+'，回看此前 30 秒的视野和队友位置。',
    text:jungle ? '进敌方野区或争河道资源前，先确认相邻两路谁能先支援。' : '压线过河前先看小地图，确认敌方打野位置和撤退路线。'
  }
  const ten=report.value?.points.find(p=>p.seconds>=600 && p.seconds<660)
  if (ten?.csDiff!=null && ten.csDiff<0 && props.game.role!=='UTILITY') return {
    reason:clock(ten.seconds)+' 时比对位少 '+(-ten.csDiff)+' 刀，结合支援收益回看这段时间。',
    text:jungle ? '每次抓人前先规划下一组野怪，抓人结束后检查有没有空跑。' : '游走或回城前先看兵线，记录回线时漏掉的兵数。'
  }
  if (first!=null) return {reason:'首次阵亡在 '+clock(first)+'，回看进场前双方站位。',text:'开团前确认队友能跟上，并给自己留一条撤退路线。'}
  return undefined
})
const added=computed(()=>goals.value.some(g=>!g.done && g.ally===props.game.champion && g.text===focus.value?.text))
function save() {
  if (!focus.value || added.value) return
  goals.value.unshift({id:crypto.randomUUID(),ally:props.game.champion,enemy:'',topic:'其他',
    text:focus.value.text,date:new Date().toLocaleDateString('zh-CN'),done:false,attempts:[]})
}
</script>

<template>
  <div class="review">
    <button :aria-expanded="expanded" @click="toggle">{{ expanded ? '收起复盘 ↑' : '单局复盘 ↓' }}</button>
    <small v-if="!expanded" role="status">{{ loading ? '正在读取时间线…' : error || (coach?.busy ? '正在生成报告…' : coach?.result ? '深度复盘已就绪 · '+coach.result.advice.title : coach?.error ? '报告生成失败，可展开重试' : report ? '时间线已就绪' : '') }}</small>
    <p v-if="expanded && loading" role="status">正在读取对局时间线…</p>
    <p v-else-if="expanded && error" role="alert">{{ error }} <button @click="expanded=false; toggle()">重试</button></p>
    <section v-if="report" v-show="expanded">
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
      <small v-if="game.deaths!==report.deaths.length">时间线与结算阵亡数不一致，部分事件可能缺失。</small>
      <Timeline :game="game" :report="report" />
      <button v-if="game.mapId===11 && game.deaths===report.deaths.length" :disabled="included"
        @click="saveProfile">{{ included?'已加入复盘画像':'加入复盘画像（仅本机）' }}</button>
      <Debrief ref="coach" v-if="game.mapId===11 && game.deaths===report.deaths.length && hero(game.champion)"
        :report="report" :game="game" :samples="samples" />
      <div class="personal" v-if="focus && game.deaths===report.deaths.length">
        <p>{{ focus.reason }}</p>
        <p>下局建议 · {{ focus.text }}</p>
        <button v-if="hero(game.champion)" :disabled="added" @click="save">{{ added ? '已在待练列表' : '加入英雄训练目标 ＋' }}</button>
        <small v-if="unsaved">浏览器保存失败，刷新后可能丢失。</small>
      </div>
    </section>
  </div>
</template>

<style scoped>
.review{grid-column:1/-1}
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
