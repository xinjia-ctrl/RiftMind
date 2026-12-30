<script setup lang="ts">
import type {Conversation} from './conversations'
import FollowUp from './FollowUp.vue'
import {reviewEvents,receiptKey,currentJob,saveJob,clearJob,receiptWindow,cancelReview,JobError,type QueueMode,type Receipt} from './reviewJobs'
import {computed,onMounted,onUnmounted,ref,watch} from 'vue'
import {recall,samplesForReport,trainingSummary,rememberLesson,type Lesson,type Observation} from './memory'
import {groups,positions,formatMetric,metricNames,type Plan} from './plan'
import {guideWarnings,type Sample} from './timeline'
import {capabilities,hero,version} from './data'
import {equipment,type Items} from './equipment'
type Game=Pick<Sample,'id'|'started'|'champion'|'role'> & {gamePatch?:string|null;mapId:number;player:number;queue:number;roster:import('./timeline').Roster}
const props=defineProps<{account:string;snapshot:string;scope:string;plan?:Plan;games:Game[];recallEnabled:boolean;saved:Sample[]}>()
const emit=defineEmits<{saved:[];remember:[sample:Sample]}>()
const dialogue=ref<InstanceType<typeof FollowUp>>()
defineExpose({focus:(n:number)=>dialogue.value?.focus(n),resume:(row:Conversation)=>dialogue.value?.resume(row)})
const selected=ref('')
const lessons=ref<Lesson[]>([])
const previous=ref<Lesson>()
const attachPlan=ref(false)
const relevant=computed(()=>props.games.filter((_,i)=>!previous.value || previous.value.number===i+1))
const memories=computed(()=>recall(groups(props.recallEnabled?props.saved:[]),props.games).filter(m=>
  relevant.value.some(g=>g.champion===m.champion && g.role===m.role)))
const training=computed(()=>{
  const plan=trainingSummary(props.plan,relevant.value)
  return plan && (!selected.value || selected.value===plan.champion+'/'+plan.role)?plan:undefined
})
function forgetLessons(){
  previous.value=undefined
  lessons.value=[]
}
function continueLesson(lesson:Lesson){
  previous.value=lesson
  question.value='请结合这场的时间线和上次练习方向，给我下局能验证的练习。'
  selected.value=''
  attachPlan.value=false
}
function planValue(n:number){
  return training.value?formatMetric(training.value.metric,n):''
}
const memory=computed(()=>memories.value.find(m=>m.champion+'/'+m.role===selected.value))
const pendingSamples=computed(()=>samplesForReport(report.value?.rows??[],props.games,props.saved))
function remember(){
  for(const sample of pendingSamples.value) emit('remember',sample)
}
const question=ref('我最近为什么输？下一场优先练什么？')
const steps=ref<string[]>([])
const progress=ref<{role:string;detail:string}[]>([])
const facts=ref<string[]>([])
const crossChecks=computed(()=>facts.value.filter(f=>f.startsWith('交叉核对 · ')).map(f=>f.slice('交叉核对 · '.length)))
type Gear={lineup:string;inventory:string;overlap:string;pressure:string;encounter:string;purchases:string;task:string}
type Card={gear?:Gear|null;number:number;hero:string;cue:string;method:string;patch:string;source:string;title:string;quote:string}
const cards=ref<Card[]>([])
const patchWarnings=computed(()=>guideWarnings(props.games,cards.value))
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
type Check={number:number;resource:boolean;fact:string;hypothesis:string;verify:string}
type Report={checks?:Check[];coverage?:string;comparison:string;caution:string;rows:{number:number;hero:string;win:boolean;deaths:number;timeline:string;sample?:Observation|null}[]}
const report=ref<Report>()
const answer=ref('')
const error=ref('')
const traceId=ref('')
const busy=ref(false)
const react=ref(false)
const usage=ref<{label:string;tokens:number[]}[]>([])
const key=computed(()=>receiptKey(props.account,props.games))
const receipt=ref<Receipt|undefined>(currentJob(props.account,key.value))
const detached=computed(()=>receipt.value && receipt.value.batch!==key.value)
const originalAnswer=ref('')
const storageIssue=ref(false)
const jobStatus=ref('')
const mode=ref<QueueMode>('unknown')
onMounted(async()=>{
  try{
    const result=await fetch('/api/v1/coach/agent/jobs/mode',{signal:AbortSignal.timeout(4000)})
    const value=(await result.json()).mode
    if(value==='local'||value==='redis') mode.value=value
  }catch{ /* Unconfirmed queues keep the 10-minute recovery window. */ }
})
const cancelling=ref(false)
function rememberJob(value?:Receipt){
  try{
    if(value) saveJob(props.account,value)
    else if(receipt.value) clearJob(props.account,receipt.value)
    storageIssue.value=false
  }catch{storageIssue.value=true}
  receipt.value=value
}
function forgetJob(){
  if(confirm('移除恢复入口不会取消后台任务。重新发起可能重复计费，确认移除？')){rememberJob();reset()}
}
async function cancel(){
  const id=receipt.value?.id
  if(!id || cancelling.value) return
  cancelling.value=true
  try{
    const page=await cancelReview(id)
    if(receipt.value?.id!==id) return
    if(page.state==='cancelled'){
      reset()
      rememberJob()
      error.value='任务已取消，已发出的请求仍可能计费。'
    }else if(!busy.value) void ask(true)
  }catch{
    if(receipt.value?.id===id) error.value='未确认取消，请读取原任务检查状态。'
  }finally{cancelling.value=false}
}
let pending:AbortController|undefined
function reset(){
  pending?.abort()
  pending=undefined
  jobStatus.value=''
  steps.value=[]
  progress.value=[]
  facts.value=[]
  cards.value=[]
  citation.value=undefined
  report.value=undefined
  usage.value=[]
  originalAnswer.value=answer.value=error.value=''
  traceId.value=''
  busy.value=false
}
watch(key,()=>{selected.value='';attachPlan.value=false;forgetLessons();reset();receipt.value=currentJob(props.account,key.value)},{flush:'sync'})
watch(()=>[training.value?.champion,training.value?.role,training.value?.metric,props.plan?.start].join('/'),()=>{attachPlan.value=false})
watch(()=>JSON.stringify(memory.value),reset)
watch([question,react,previous,attachPlan],reset)
onUnmounted(reset)
async function ask(resume=false){
  if(!resume && capabilities.value?.deepseek===false) return
  if(busy.value || (resume?!receipt.value:!!receipt.value || !question.value.trim())) return
  reset()
  const job=receipt.value??{id:crypto.randomUUID(),react:react.value,started:Date.now(),mode:mode.value,batch:key.value}
  rememberJob(job)
  const controller=new AbortController()
  pending=controller
  busy.value=true
  jobStatus.value=resume?'恢复原任务':'提交中'
  const timeout=setTimeout(()=>controller.abort('timeout'),200000)
  try {
    const query=resume?undefined:{question:question.value.trim(),snapshot:props.snapshot,memory:memory.value,react:job.react,
      training:attachPlan.value?training.value:undefined,
      previous:previous.value?{number:previous.value.number,kind:previous.value.kind}:undefined}
    for await(const {type,data} of reviewEvents(job.id,query,controller.signal,text=>{
      if(pending===controller) jobStatus.value=text
    })){
      if(pending!==controller) return
      // Event numbers refer to the old ordered snapshot. Never feed them to current tools.
      if(detached.value){
        if(type==='done' || type==='error'){
          if(type==='done') originalAnswer.value=data
          else error.value=data
          rememberJob()
          return
        }
        continue
      }
      switch(type){
        case 'trace': traceId.value=data.id; break
        case 'agent': progress.value.push(data); break
        case 'step': steps.value.push(data); break
        case 'card': cards.value.push(data); break
        case 'citation': citation.value=data; break
        case 'facts': facts.value.push(...data); break
        case 'report': report.value=data; break
        case 'usage': {
          const label=report.value?'选练习':job.react?'第 '+(usage.value.length+1)+' 轮决策':'规划'
          usage.value.push({label,tokens:data})
          break
        }
        case 'error': rememberJob();error.value=data; return
        case 'done':
          rememberJob()
          answer.value=data
          lessons.value=rememberLesson(lessons.value,data,cards.value.find(c=>c.number===citation.value))
          return
      }
    }
  } catch(e) {
    if(pending===controller){
      if(!resume && e instanceof JobError && [400,403,429].includes(e.status)) rememberJob()
      error.value=controller.signal.aborted?'已停止等待，后台任务可能继续执行。':
        e instanceof JobError?e.message:'连接中断，可恢复原任务。未自动重发模型请求。'
    }
  } finally {
    clearTimeout(timeout)
    if(pending===controller){busy.value=false;pending=undefined;jobStatus.value=''}
  }
}
</script>
<template>
  <section class="agent">
    <strong>多场复盘</strong>
    <small v-if="capabilities?.deepseek===false">本地模式可以直接在下方查时间线。如需云端复盘，请用 deepseek.command 启动。</small>
    <template v-if="capabilities?.deepseek!==false || receipt || busy || cards.length">
    <small v-if="mode==='redis'">Redis 共享队列 · 提交后，战绩快照保留 10 分钟，问题和复盘结果保留 {{receiptWindow(mode).label}}。</small>
    <small v-else-if="mode==='local'">本机内存队列 · 任务保留 {{receiptWindow(mode).label}}，服务重启后失效。</small>
    <small v-else>暂未确认任务存储模式。</small>
    <p>分析本次查询中的召唤师峡谷对局。可指定一位自己使用的英雄，例如「我最近玩赵信为什么输？」</p>
    <small v-if="!lessons.length && !memories.length && !training">
      完成带攻略的复盘后可接着练。保存到画像的较早对局和匹配的训练计划，可在下次复盘时选择附上。
    </small>
    <section v-if="lessons.length" class="lessons">
      <b>本批练习</b> · 仅本页保留最近 3 条带攻略的练习
      <button :disabled="busy" @click="forgetLessons">清空</button>
      <div v-for="l in lessons" :key="l.number+l.kind">
        <button :disabled="busy" @click="continueLesson(l)">接着练 · 第{{ l.number }}场 {{ l.hero }} · {{ l.kind }}</button>
        <small>{{ l.exercise }}</small>
      </div>
    </section>
    <p v-if="previous">本次只复盘第{{ previous.number }}场，附上「{{ previous.kind }}」方向，不发送原问答。
      <button class="preset" :disabled="busy" @click="previous=undefined">取消关联</button>
    </p>
    <div v-if="memories.length" class="memory">
      <label>复盘记忆
        <select v-model="selected" :disabled="busy" aria-label="附加历史摘要">
          <option value="">不附加历史画像</option>
          <option v-for="m in memories" :key="m.champion+'/'+m.role" :value="m.champion+'/'+m.role">
            {{ hero(m.champion)?.name ?? m.champion }} · {{ positions[m.role] }} · 此前 {{ m.games }} 场
          </option>
        </select>
      </label>
      <small v-if="memory">本次会附上同英雄、同位置、同模式的前 90 天摘要。此前 {{ memory.games }} 场中有 {{ memory.early }} 场在 10 分钟前阵亡，{{ memory.gap==null?'缺少经济数据':memory.compared+' 场的 10 分钟平均对位经济差为 '+memory.gap+' 金' }}。不包含对局编号。</small>
      <small v-if="memory?.windows">
        再前三场 → 最近三场，前 10 分钟有阵亡 {{ memory.windows.priorEarly }} → {{ memory.windows.recentEarly }} 场。
        <template v-if="memory.windows.priorGold!=null && memory.windows.recentGold!=null">
          10 分钟平均对位经济差 {{ memory.windows.priorGold }} → {{ memory.windows.recentGold }} 金。
        </template>
        <template v-else>经济采样不全，跳过分组比较。</template>
        此前 {{ memory.games }} 场中有 {{ memory.windows.multi }} 场出现多人参与击杀你。
      </small>
    </div>
    <label v-if="training" class="mode">
      <input type="checkbox" v-model="attachPlan" :disabled="busy">
      附上{{ hero(training.champion)?.name || training.champion }} · {{ positions[training.role] }}训练进度
      <small>{{ metricNames[training.metric] }} · 训练前 {{ planValue(training.baseline) }}
        · 已记录 {{ training.count }}/3 场{{ training.after==null?'，满三场后比较':'，训练后 '+planValue(training.after) }}。可能与战绩重叠，单独参考。</small>
    </label>
    <button class="preset" :disabled="busy" @click="question='结合双方阵容、出装和首次阵亡，我下局该怎么选装备？'">填入阵容与出装问题 →</button>
    <label class="mode">
      <input type="checkbox" v-model="react" :disabled="busy">
      逐步复盘（ReAct） · 根据每轮证据决定下一步，最多调用 4 次 DeepSeek
    </label>
    <template v-if="react">
      <small>读取时间线后自动核对经济、补刀或资源事件。只剩一个动作时跳过模型决策。</small>
      <button class="preset" :disabled="busy" @click="question='经济回落时补刀差有没有扩大？敌方拿资源前我是否阵亡？'">填入经济与资源核对问题 →</button>
    </template>
    <form @submit.prevent="ask(false)">
      <input v-model="question" aria-label="战绩复盘问题" maxlength="120" :disabled="busy">
      <button v-if="busy" class="btn" type="button" @click="pending?.abort()">停止等待</button>
      <button v-else-if="receipt" type="button" class="btn primary" :disabled="cancelling" @click="ask(true)">恢复原任务</button>
      <button v-else class="btn primary" :disabled="!question.trim() || capabilities?.deepseek===false">请 DeepSeek 复盘 · 最多 {{react?4:2}} 次</button>
    </form>
    <small v-if="storageIssue" role="alert">任务回执未能保存或清理，请勿重复提交。</small>
    <p v-if="originalAnswer" class="answer"><b>原战绩复盘 · 场次编号仅对应提交时的战绩</b><br>{{originalAnswer}}</p>
    <div v-if="receipt" class="job" role="status">
      <small v-if="detached">战绩或顺序已变化。恢复只读原任务，不关联当前场次。</small>
      {{jobStatus || '有可恢复的任务'}} · {{receipt.react?'ReAct':'规划'}} · {{new Date(receipt.started).toLocaleTimeString()}}
      <button type="button" :disabled="cancelling" @click="cancel">取消任务</button>
      <button v-if="!busy" type="button" :disabled="cancelling" @click="forgetJob">移除恢复入口</button>
      <small>停止等待不会取消任务。提交后 {{receiptWindow(receipt.mode).label}} 内可重新查询同一 Riot ID 恢复原任务（访客限本标签页），恢复时不会提交新问题。{{receipt.mode==='redis'?'执行节点失联时不会自动重跑。':''}}</small>
    </div>
    <small>本次最多调用 {{ react?4:2 }} 次 DeepSeek，发送问题、选中对局的统计、时间线摘要及相关攻略。分析败因时优先读取负局（最多 5 场），其他问题最多 2 场。手动关联的练习方向、画像与训练摘要也会发送。询问阵容或装备时还会发送双方英雄、本人结算装备、购买时点和承伤摘要。请勿在问题里填写账号或密钥。</small>
    <small v-if="traceId">本次执行编号：{{traceId}}</small>
    <p v-if="error" role="alert">{{ error }}</p>
    <section v-if="report" class="diagnosis">
      <strong>{{report.coverage || '本次战绩核对'}}</strong>
      <template v-for="(check,i) in report.checks" :key="check.number">
        <details :open="i===0">
          <summary>第{{check.number}}场 · {{report.rows.find(r=>r.number===check.number)?.hero}} · {{check.fact}}</summary>
          <p><b>待验证假设</b>　{{check.hypothesis}}</p>
          <p><b>回看验证</b>　{{check.verify}}</p>
          <button class="preset" @click="dialogue?.focus(check.number,check.resource)">追问第{{check.number}}场 →</button>
        </details>
      </template>
      <p v-if="report.checks?.length===0 && report.rows.some(r=>!r.win)">负局中没有足够的事件证据定位转折，仅凭阵亡统计无法确定败因。</p>
      <p class="answer" v-if="answer"><b>下局练习</b>　{{ answer }}</p>
    </section>
    <details v-if="crossChecks.length" open>
      <summary>时间线交叉核对 · {{crossChecks.length}} 条</summary>
      <p v-for="(fact,i) in crossChecks" :key="i">{{fact}}</p>
    </details>
    <details v-if="progress.length">
      <summary>复盘分工与进度</summary>
      <section class="team" aria-label="复盘分工" aria-live="polite">
      <div v-for="item in progress" :key="item.role">
        <b>{{ item.role }}</b><span>{{ item.detail }}</span>
      </div>
    </section>
    </details>
    <details v-if="steps.length">
      <summary>{{ busy ? steps[steps.length-1] : '查看执行过程' }}</summary>
      <ol><li v-for="(step,i) in steps" :key="i">{{ step }}</li></ol>
    </details>
    <section v-if="report" class="report" aria-label="战绩核对">
      <b>{{ report.comparison }}</b>
      <div v-for="row in report.rows" :key="row.number" class="game">
        <strong>第{{ row.number }}场 · {{ row.hero }} · {{ row.win?'胜':'负' }} · 阵亡 {{ row.deaths }} 次</strong>
        <span>{{ row.timeline }}</span>
        <button @click="dialogue?.focus(row.number,report.checks?.some(c=>c.number===row.number && c.resource))">追问这场</button>
      </div>
      <small>{{ report.caution }}</small>
      <button v-if="pendingSamples.length" type="button" class="btn" :disabled="busy" @click="remember">记住这 {{ pendingSamples.length }} 场 · 仅本机</button>
      <small v-else-if="report.rows.some(r=>r.sample)">有效场次已在本机画像中。</small>
      <small v-else>没有可保存的完整 10 分钟采样，可在单局复盘中查看。</small>
    </section>
    <aside v-if="patchWarnings.length" class="patch-warning" role="note" aria-label="攻略版本提示">
      <div v-for="row in patchWarnings" :key="row.number">第{{row.number}}场 · {{row.note}}</div>
    </aside>
    <details v-if="cards.length">
      <summary>查看 {{cards.length}} 条攻略与练习依据</summary>
      <div class="references">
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
    </details>
    <details v-if="facts.length">
      <summary>查看 {{ facts.length }} 条依据</summary>
      <p v-for="(f,i) in facts" :key="i">{{ displayItems(f) }}</p>
    </details>
    <p class="answer" v-if="answer && !report">{{answer}}</p>
    <small v-for="{label,tokens:u} in usage" :key="label">{{ label }} · {{ u.some(n=>n<0)?'用量未知':'输入 '+u[0]+' / 输出 '+u[1]+' tokens' }}</small>
    </template>
    <FollowUp ref="dialogue" :account="account" @saved="emit('saved')" :key="scope" :snapshot="snapshot" :games="games" />
  </section>
</template>
<style scoped>
.job{background:var(--paper);padding:10px;margin-top:8px;font-size:14px}.job button{color:var(--red);margin-left:10px}
.diagnosis{margin:16px 0;padding:16px;border-left:3px solid #225d56;background:#eff6f1}
.diagnosis strong,.diagnosis b{color:#225d56}
.diagnosis summary{font-weight:600}
.agent{font-size:16px;padding:16px;background:#fff9;border-left:3px solid var(--red);margin:16px 0;line-height:1.65}
.lessons{background:var(--paper);padding:10px 14px;margin:10px 0;font-size:14px}
.lessons button{color:var(--red);margin:4px 0}.lessons small{margin:0 0 6px}
.preset{color:var(--red);font-size:14px;margin-bottom:8px}
.gear{background:#fff9;padding:6px 12px;margin:10px 0;border-left:2px solid #225d56}
form{display:flex;gap:8px;flex-wrap:wrap}
.mode{display:block;margin-bottom:10px;font-size:14px;cursor:pointer}
form input{flex:1 1 240px;min-width:0;background:white;border:1px solid var(--line);padding:10px}
.team{display:grid;gap:6px;margin-top:14px;font-size:14px}
.team div{display:grid;grid-template-columns:6em 1fr;gap:8px;background:var(--paper);padding:8px 12px}
.team b{color:#225d56}
ol{font-size:14px;color:var(--quiet)}
small{display:block;color:var(--quiet);font-size:14px;margin-top:8px}
summary{cursor:pointer;color:var(--red);margin-top:10px}
p{margin:8px 0;overflow-wrap:anywhere}
.memory{margin-bottom:10px}.memory select{padding:6px;background:white;border:1px solid var(--line);max-width:100%}.report button{margin-top:10px}
.report{margin:14px 0;background:var(--paper);padding:12px 16px}
.game{display:flex;flex-wrap:wrap;justify-content:space-between;gap:4px 12px;padding:8px 0;border-bottom:1px solid var(--line);font-size:16px}
.references{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr));gap:10px}
.references section{border:1px solid var(--line);padding:14px;overflow-wrap:anywhere}
.references strong{float:right;color:#225d56;font-size:14px}
.references .picked{border-color:#225d56;background:#eff6f1}
.patch-warning{margin:12px 0;padding:10px 14px;border-left:3px solid #bf8725;background:#fff7e6;color:#694716;font-size:14px;line-height:1.6}
.answer{white-space:pre-wrap}
</style>
