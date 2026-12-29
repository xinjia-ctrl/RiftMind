<script setup lang="ts">
import {computed,onMounted,onUnmounted,ref,watch} from 'vue'
import {hero} from './data'
import {patchNote,clock,type Report} from './timeline'
import {matchingReports,type Game} from './focus'
import Timeline from './Timeline.vue'

type Query={riotId:string;queue:number}
type Saved={
  game:Game
  timeline:Report
  stats:{drop:number;csChange:number|null;windowDeaths:number;enemyObjectives:number}
  coaching:{mode:string;patch:string;advice:{title:string;action:string;source:{title:string;text:string}}}
  from:number;to:number
}
type Status={running:boolean;state:{query:Query|null;enabled:boolean;next:number;last:number;
  failures:number;message:string;reports:Saved[]}}
const props=defineProps<{account:string;queue:number;blocked:boolean;visible:boolean}>()
const emit=defineEmits<{active:[value:boolean]}>()
const data=ref<Status>()
const error=ref('')
const busy=ref(false)
const open=ref('')
const modes:Record<number,string>={0:'所有模式',420:'单双排',440:'灵活排位'}
const time=(ms:number)=>new Date(ms).toLocaleString('zh-CN')
const name=(id:string)=>hero(id)?.name || id
let timer:ReturnType<typeof setTimeout>|undefined
let controller:AbortController|undefined
function schedule() {
  clearTimeout(timer)
  if (props.visible) timer=setTimeout(()=>refresh(),data.value?.running?4000:20000)
}
async function refresh(action:''|'start'|'pause'|'clear'='') {
  if (busy.value || (!action && controller)) return
  if (action==='clear' && !confirm('停止并删除本机后台任务及其全部报告？浏览器画像和训练计划会保留。')) return
  const query=data.value?.state.query ?? {riotId:props.account.trim(),queue:props.queue}
  controller?.abort()
  const request=new AbortController()
  controller=request
  busy.value=!!action
  const timeout=setTimeout(()=>request.abort(),10000)
  try {
    const path=action && action!=='clear'?'/'+action:''
    const response=await fetch('/api/v1/background'+path,{
      method:action==='clear'?'DELETE':action?'POST':'GET',
      headers:{'Content-Type':'application/json'},
      body:action?JSON.stringify(query):undefined,signal:request.signal
    })
    if (!response.ok) throw Error(response.status===409?'任务已变更，请刷新后重试。':
      response.status===400?'请先填写游戏名#标签。':'后台服务不可用，请确认已启动 v2.6 或更高版本。')
    const next:Status=await response.json()
    if (controller!==request) return
    if (next.state.query?.riotId!==data.value?.state.query?.riotId) open.value=''
    data.value=next
    emit('active',next.state.enabled || next.running)
    error.value=''
    if (action==='clear') open.value=''
  } catch (e) {
    if (controller===request) error.value=e instanceof Error?e.message:'无法读取任务状态。'
  } finally {
    clearTimeout(timeout)
    if (controller===request) {
      controller=undefined
      busy.value=false
      schedule()
    }
  }
}
watch(()=>props.visible,v=>{if(v) void refresh(); else clearTimeout(timer)})
onMounted(()=>{if(props.visible) void refresh()})
onUnmounted(()=>{clearTimeout(timer);controller?.abort();controller=undefined})
const matching=computed(()=>matchingReports(data.value?.state,props.account,props.queue))
defineExpose({matching,canPause:computed(()=>data.value?.state.enabled && !busy.value),pause:()=>refresh('pause')})
</script>

<template>
  <aside>
    <div class="controls">
      <strong>服务端同步</strong>
      <template v-if="data?.state.query">
        <span>{{ data.state.query.riotId }} · {{ modes[data.state.query.queue] }}</span>
        <button v-if="data.state.enabled" :disabled="busy" @click="refresh('pause')">暂停</button>
        <button v-else :disabled="busy || blocked" @click="refresh('start')">恢复原任务</button>
        <button :disabled="busy" @click="refresh('clear')">清除任务与报告</button>
      </template>
      <button v-else-if="data?.state.message.includes('读取失败')" @click="refresh('clear')">清除损坏的任务</button>
      <button v-else :disabled="!data || busy || blocked || !account.trim()" @click="refresh('start')">用上方账号和模式开启</button>
      <button :disabled="busy" @click="refresh()">刷新状态</button>
    </div>
    <small>关网页后继续运行，需保持电脑唤醒和本地服务开启。仅在本机保存一个账号和最近 50 份报告，不读取浏览器画像。</small>
    <p v-if="error" role="alert">{{ error }}</p>
    <template v-if="data">
      <p role="status">{{ data.running ? (data.state.enabled?'正在同步':'正在结束当前请求') : data.state.message }}
        <span v-if="data.state.last"> · 上次完成 {{ time(data.state.last) }}</span>
        <span v-if="data.state.enabled && !data.running"> · 下次 {{ time(data.state.next) }}</span>
      </p>
      <details v-if="data.state.reports.length">
        <summary>后台复盘记录（{{ data.state.reports.length }}）</summary>
        <section v-for="r in data.state.reports" :key="r.game.id">
          <button :aria-expanded="open===r.game.id" @click="open=open===r.game.id?'':r.game.id">
            {{ time(r.game.started) }} · {{ name(r.game.champion) }} · {{ r.game.win?'胜':'负' }}
            {{ r.game.kills }}/{{ r.game.deaths }}/{{ r.game.assists }} · {{ r.coaching.advice.title }}
          </button>
          <div v-if="open===r.game.id">
            <p>{{ clock(r.from) }}–{{ clock(r.to) }} · 阵亡 {{ r.stats.windowDeaths }} 次，敌方取得 {{ r.stats.enemyObjectives }} 个史诗野怪。
              <span v-if="r.stats.drop">相对经济减少 {{ r.stats.drop }} 金。</span>
              <span v-if="r.stats.csChange!=null">补刀差变化 {{ r.stats.csChange }} 刀。</span>
            </p>
            <p v-if="patchNote(r.game.gamePatch,r.coaching.patch)" role="note">{{ patchNote(r.game.gamePatch,r.coaching.patch) }}</p>
            <p><b>{{ r.coaching.mode }}</b>　{{ r.coaching.advice.action }}</p>
            <small>{{ r.coaching.patch }} · {{ r.coaching.advice.source.title }}　{{ r.coaching.advice.source.text }}</small>
            <Timeline :game="r.game" :report="r.timeline" />
          </div>
        </section>
      </details>
    </template>
  </aside>
</template>
<style scoped>
aside{margin:18px 0;padding:15px 18px;background:#fff9;border-left:3px solid var(--red);overflow-wrap:anywhere}
.controls{display:flex;gap:10px 18px;align-items:center;flex-wrap:wrap}
button,summary{cursor:pointer;color:var(--red);text-align:left}
button:disabled{color:var(--quiet);cursor:default}
small{display:block;color:var(--quiet);margin:6px 0}
p{font-size:14px;margin:6px 0}
section{padding:10px 0;border-top:1px solid var(--line)}
details{margin-top:10px}
</style>
