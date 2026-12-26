<script setup lang="ts">
import {agentEvents} from './agentEvents'
import {computed,onUnmounted,ref,watch} from 'vue'
import {recall,samplesForReport,type Observation} from './memory'
import {groups,positions} from './plan'
import type {Sample} from './timeline'
import {hero,version} from './data'
import {equipment,type Items} from './equipment'
type Game=Pick<Sample,'id'|'started'|'champion'|'role'> & {mapId:number}
const props=defineProps<{snapshot:string;scope:string;games:Game[];saved:Sample[]}>()
const emit=defineEmits<{remember:[sample:Sample]}>()
const memories=computed(()=>recall(groups(props.saved),props.games))
const selected=ref('')
const memory=computed(()=>memories.value.find(m=>m.champion+'/'+m.role===selected.value))
const pendingSamples=computed(()=>samplesForReport(report.value?.rows??[],props.games,props.saved))
function remember(){
  for(const sample of pendingSamples.value) emit('remember',sample)
}
const question=ref('我最近为什么输？下一场优先练什么？')
const steps=ref<string[]>([])
const facts=ref<string[]>([])
type Gear={lineup:string;inventory:string;overlap:string;pressure:string;encounter:string;purchases:string;task:string}
type Card={gear?:Gear|null;number:number;hero:string;cue:string;method:string;patch:string;source:string;title:string;quote:string}
const cards=ref<Card[]>([])
const items=ref<Items>({})
const displayItems=(text:string)=>text.replace(/装备 #(\d+)/g,(raw,id)=>items.value[id]?.name || raw)
watch([()=>cards.value.some(c=>c.gear?.inventory.includes('装备 #')),version],async ([needed,patch],_,cleanup)=>{
  items.value={}
  if (!needed) return
  let active=true
  cleanup(()=>{active=false})
  const data=await equipment(patch)
  if (active) items.value=data
})
const citation=ref<number>()
type Report={comparison:string;caution:string;rows:{number:number;hero:string;win:boolean;deaths:number;timeline:string;sample?:Observation|null}[]}
const report=ref<Report>()
const answer=ref('')
const error=ref('')
const busy=ref(false)
const usage=ref<number[][]>([])
let pending:AbortController|undefined
function reset(){
  pending?.abort()
  pending=undefined
  steps.value=[]
  facts.value=[]
  cards.value=[]
  citation.value=undefined
  report.value=undefined
  usage.value=[]
  answer.value=error.value=''
  busy.value=false
}
watch(()=>props.scope,()=>{selected.value='';reset()})
watch(()=>JSON.stringify(memory.value),reset)
watch(question,reset)
onUnmounted(reset)
async function ask(){
  if(busy.value || !question.value.trim()) return
  reset()
  const controller=new AbortController()
  pending=controller
  busy.value=true
  const timeout=setTimeout(()=>controller.abort('timeout'),110000)
  try {
    const response=await fetch('/api/v1/coach/agent',{method:'POST',signal:controller.signal,
      headers:{'Content-Type':'application/json','X-RiftMind-Cloud':'1'},
      body:JSON.stringify({question:question.value.trim(),snapshot:props.snapshot,memory:memory.value})})
    if(!response.ok || !response.body) throw Error()
    for await(const {type,data} of agentEvents(response.body)){
      if(pending!==controller) return
      switch(type){
        case 'step': steps.value.push(data); break
        case 'card': cards.value.push(data); break
        case 'citation': citation.value=data; break
        case 'facts': facts.value.push(...data); break
        case 'report': report.value=data; break
        case 'usage': usage.value.push(data); break
        case 'error': error.value=data; return
        case 'done': answer.value=data; return
      }
    }
  } catch {
    if(pending===controller) error.value=controller.signal.reason==='timeout'?'复盘超时，已停止等待。':
      controller.signal.aborted?'已停止等待，已发送的请求仍可能计费。':'复盘未完成，请检查本地服务。'
  } finally {
    clearTimeout(timeout)
    if(pending===controller){busy.value=false;pending=undefined}
  }
}
</script>
<template>
  <section class="agent">
    <strong>智能复盘</strong>
    <p>分析本次查询中的召唤师峡谷对局。可指定一位自己使用的英雄，例如「我最近玩赵信为什么输？」</p>
    <div v-if="memories.length" class="memory">
      <label>复盘记忆
        <select v-model="selected" :disabled="busy" aria-label="附加历史摘要">
          <option value="">只看本次战绩</option>
          <option v-for="m in memories" :key="m.champion+'/'+m.role" :value="m.champion+'/'+m.role">
            {{ hero(m.champion)?.name ?? m.champion }} · {{ positions[m.role] }} · 此前 {{ m.games }} 场
          </option>
        </select>
      </label>
      <small v-if="memory">本次会附上同英雄同位置的跨模式摘要。此前 {{ memory.games }} 场中有 {{ memory.early }} 场在 10 分钟前阵亡，{{ memory.gap==null?'缺少经济数据':memory.compared+' 场的 10 分钟平均对位经济差为 '+memory.gap+' 金' }}。不包含对局编号。</small>
    </div>
    <button class="preset" :disabled="busy" @click="question='结合双方阵容、出装和首次阵亡，我下局该怎么选装备？'">填入阵容与出装问题 →</button>
    <form @submit.prevent="ask">
      <input v-model="question" aria-label="战绩复盘问题" maxlength="120" :disabled="busy">
      <button v-if="busy" class="btn" type="button" @click="pending?.abort()">停止等待</button>
      <button v-else class="btn primary" :disabled="!question.trim()">请 DeepSeek 复盘</button>
    </form>
    <small>点击后最多调用两次 DeepSeek，发送问题、选中对局的统计、最多两场时间线摘要及相关攻略。询问阵容或装备时还会发送双方英雄、本人结算装备、购买时点和承伤摘要。请勿在问题里填写账号或密钥。</small>
    <div v-if="steps.length" role="status">{{ steps.join(' → ') }}</div>
    <section v-if="report" class="report" aria-label="战绩核对">
      <b>{{ report.comparison }}</b>
      <div v-for="row in report.rows" :key="row.number" class="game">
        <strong>第{{ row.number }}场 · {{ row.hero }} · {{ row.win?'胜':'负' }} · 阵亡 {{ row.deaths }} 次</strong>
        <span>{{ row.timeline }}</span>
      </div>
      <small>{{ report.caution }}</small>
      <button v-if="pendingSamples.length" type="button" class="btn" :disabled="busy" @click="remember">记住这 {{ pendingSamples.length }} 场 · 仅本机</button>
      <small v-else-if="report.rows.some(r=>r.sample)">有效场次已在本机画像中。</small>
      <small v-else>没有可保存的完整 10 分钟采样，可在单局复盘中查看。</small>
    </section>
    <div v-if="cards.length" class="references">
      <section v-for="c in cards" :key="c.number" :class="{picked:c.number===citation}">
        <b>第{{ c.number }}场 · {{ c.hero }}</b>
        <strong v-if="c.number===citation">练习依据</strong>
        <p>{{ c.cue }}</p>
        <div class="gear" v-if="c.gear">
          <p>{{ c.gear.lineup }}</p>
          <p><b>结算六格</b>　{{ displayItems(c.gear.inventory) }}</p>
          <p v-if="c.gear.purchases">{{ displayItems(c.gear.purchases) }}</p>
          <p v-if="c.gear.overlap">{{ displayItems(c.gear.overlap) }}</p>
          <p>{{ c.gear.pressure }}</p>
          <p v-if="c.gear.encounter">{{ c.gear.encounter }}</p>
          <p>{{ c.gear.task }}</p>
          <small>结算栏无法还原购买顺序。全场承伤包含非英雄来源，不能据此判断单次阵亡原因。</small>
        </div>
        <small>{{ c.method }} · {{ c.patch }} · {{ c.source }}</small>
        <details :open="c.number===citation">
          <summary>{{ c.title }}</summary>
          <p>{{ c.quote }}</p>
        </details>
      </section>
    </div>
    <small v-if="cards.length">资源只关联阵亡后 60 秒内首次符合条件的敌方击杀，经济回落按连续三分钟比较。事件先后无法证明因果。</small>
    <details v-if="facts.length">
      <summary>查看 {{ facts.length }} 条依据</summary>
      <p v-for="(f,i) in facts" :key="i">{{ displayItems(f) }}</p>
    </details>
    <p v-if="error" role="alert">{{ error }}</p>
    <p class="answer" v-if="answer"><b>下局练习</b>　{{ answer }}</p>
    <small v-for="(u,i) in usage" :key="i">{{ i?'选练习':'规划' }} · {{ u.some(n=>n<0)?'用量未知':'输入 '+u[0]+' / 输出 '+u[1]+' tokens' }}</small>
  </section>
</template>
<style scoped>
.agent{padding:16px;background:#fff9;border-left:3px solid var(--red);margin:16px 0;line-height:1.65}
.preset{color:var(--red);font-size:14px;margin-bottom:8px}
.gear{background:#fff9;padding:6px 12px;margin:10px 0;border-left:2px solid #225d56}
form{display:flex;gap:8px;flex-wrap:wrap}
input{flex:1 1 240px;min-width:0;background:white;border:1px solid var(--line);padding:10px}
small,[role=status]{display:block;color:var(--quiet);font-size:13px;margin-top:8px}
summary{cursor:pointer;color:var(--red);margin-top:10px}
p{margin:8px 0;overflow-wrap:anywhere}
.memory{margin-bottom:10px}.memory select{padding:6px;background:white;border:1px solid var(--line);max-width:100%}.report button{margin-top:10px}
.report{margin:14px 0;background:var(--paper);padding:12px 16px}
.game{display:flex;flex-wrap:wrap;justify-content:space-between;gap:4px 12px;padding:8px 0;border-bottom:1px solid var(--line);font-size:14px}
.references{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr));gap:10px}
.references section{border:1px solid var(--line);padding:14px;overflow-wrap:anywhere}
.references strong{float:right;color:#225d56;font-size:13px}
.references .picked{border-color:#225d56;background:#eff6f1}
.answer{white-space:pre-wrap}
</style>
