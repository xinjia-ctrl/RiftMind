<script setup lang="ts">
import {sessionData,username} from './account.ts'
import Home from './Home.vue'
import RoundProgress from './RoundProgress.vue'
import {resolveMatch} from './journey'
import {overview,restore,type Overview,type MatchSummary} from './home'
import {eligibleSample,positions as roles} from './plan'
import {interval,delay,runQueue} from './sync'
import { ref, computed, nextTick, onUnmounted, watch } from 'vue'
import type {Conversation} from './conversations'
import {championId,createHistoryImport} from './historyImport'
import {isRift,latestRift,type Game} from './focus'
import {selectTrainingAccount,trainingAccount} from './training'
import Training from './Training.vue'
import MatchFocus from './MatchFocus.vue'
import Background from './Background.vue'
import ConversationList from './ConversationList.vue'
import ReviewStats from './ReviewStats.vue'
import ReviewAgent from './ReviewAgent.vue'
import Profile from './Profile.vue'
import Scoreboard from './Scoreboard.vue'
import Review from './Review.vue'
import { hero,icon,standalone,capabilities } from './data'
const conversations=ref<InstanceType<typeof ConversationList>>()
const reviewAgent=ref<InstanceType<typeof ReviewAgent>>()
const profile=ref<InstanceType<typeof Profile>>()
const props=defineProps<{visible:boolean;home:boolean;training:boolean}>()
const offline=computed(()=>standalone || capabilities.value?.riot===false)
const background=ref(false)
const worker=ref<InstanceType<typeof Background>>()
const available=computed(()=>worker.value?.matching??[])
watch(background,active=>{if(active && auto.value) stop()})
const emit=defineEmits<{navigate:[view:number];demo:[index:number];brief:[ally:string,enemy:string]}>()
const modes:Record<number,string> = {420:'单双排',440:'灵活排位',450:'极地大乱斗',400:'匹配征召',430:'匹配'}
const key='rm.home.v1'
const summary=ref<Overview>()
try { summary.value=restore(sessionData().getItem(key)) } catch {}
const riotId=ref(summary.value?.account ?? '')
const queue=ref(summary.value?.queue ?? 0)
const reviewBox=ref<HTMLDetailsElement>()
const localOnly=ref(false)
const selectedId=ref('')
const games=computed(()=>result.value?.games.filter(isRift)??[])
const selectedGame=computed(()=>games.value.find(g=>g.id===selectedId.value))
const activeReview=computed(()=>reviews.value.find(r=>r.gameId===selectedId.value))
const canAsk=computed(()=>!!result.value?.snapshot && games.value.length>0)
const logs=ref<string[]>([])
const name=(id:string)=>hero(id)?.name||id
const date=(g:Game)=>new Date(g.started).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'})
async function selectMatch(id:string){
  relocation.value=''
  selectedId.value=id
  await nextTick()
  if(id===selectedId.value && !activeReview.value?.loading) void activeReview.value?.inspect()
}
async function openMatch(id:string){
  if(busy.value || !games.value.some(g=>g.id===id))return
  emit('navigate',7)
  await selectMatch(id)
}
function openSummary(index:number){
  const row=summary.value?.games[index]
  if(!row || busy.value)return
  if(!result.value)return search(row)
  const game=result.value.games[index]
  if(game && isRift(game))return openMatch(game.id)
}
function openReview(){
  if(!reviewBox.value)return
  reviewBox.value.open=true
  reviewBox.value.scrollIntoView({block:'start'})
}
async function ask(row?:Conversation){
  if(!reviewBox.value || !result.value)return
  reviewBox.value.open=true
  if(row) reviewAgent.value?.resume(row)
  else {
    const index=result.value.games.findIndex(g=>g.id===selectedId.value)
    if(index>=0) await reviewAgent.value?.focus(index+1)
  }
}
function showTraining(){
  const game=selectedGame.value
  if(game)profile.value?.showMatch(game.champion,game.role)
  emit('navigate',9)
}
async function jump(target:'review'|'training') {
  emit('navigate',target==='training'?9:7)
  await nextTick()
  if(target==='review') await ask()
}
const busy = ref(false)
const error = ref('')
const relocation=ref('')
const result = ref<{games:Game[];skipped:number;snapshot:string}>()
const wins = computed(() => result.value?.games.filter(g=>g.win).length || 0)
const auto=ref(false)
const remember=ref(false)
const added=ref(0)
const last=ref('')
const progress=ref('')
const collecting=ref(false)
const collection=ref('')
const reviews=ref<InstanceType<typeof Review>[]>([])
watch(()=>props.visible,async visible=>{
  if(!visible || !selectedId.value || auto.value || collecting.value) return
  await nextTick()
  const review=activeReview.value
  if(review && !review.report && !review.loading && !review.error) void review.inspect()
})
let timer:ReturnType<typeof setTimeout>|undefined
let running:AbortController|undefined
function stop() {
  auto.value=false
  clearTimeout(timer)
  running?.abort()
  progress.value=''
}
onUnmounted(stop)
function clear() {
  stop()
  collection.value=''
  localOnly.value=false
  selectedId.value=''
  logs.value=[]
  remember.value=false
  added.value=0
  result.value=undefined
  summary.value=undefined
  try { sessionData().removeItem(key) } catch {}
  relocation.value=error.value=last.value=''
}
watch(riotId,selectTrainingAccount,{immediate:true,flush:'sync'})
watch([riotId,queue],clear,{flush:'sync'})
const {importRow,saveReports}=createHistoryImport(()=>profile.value,game=>date(game)+' · '+name(game.champion)+'　')
async function importReports(){
  if(!profile.value || busy.value || auto.value) return
  logs.value=[]
  const saved=await saveReports(available.value,message=>logs.value.push(message))
  if(saved===undefined)return
  collection.value='后台记录已导入 '+saved+' 场，跳过 '+(logs.value.length-saved)+' 场。'
}
async function collectGames(){
  if(busy.value || auto.value || !result.value || !profile.value) return
  const controller=new AbortController()
  running=controller
  busy.value=collecting.value=true
  collection.value=''
  logs.value=[]
  let saved=0
  const selected=[...games.value].sort((a,b)=>a.started-b.started)
  const jobs=selected.map(game=>async(signal:AbortSignal)=>{
    const log=(message:string)=>logs.value.push(date(game)+' · '+name(game.champion)+'　'+message)
    const review=reviews.value.find(r=>r.gameId===game.id)
    if(!review || !profile.value){log('未读到对局');return}
    if(profile.value.rows.some(r=>r.id===game.id && r.queue!=null)){log('已在画像中');return}
    const failed=await review.inspect()
    if(signal.aborted) return
    const row=review.sample
    if(failed){log(review.error || '时间线正在读取');return failed}
    if(await importRow(row,log)) saved++
  })
  try{
    const failure=await runQueue(jobs,controller.signal,n=>{progress.value='读取时间线 '+n+'/'+jobs.length})
    if(running===controller){
      const reason=controller.signal.aborted?'已停止。':failure?.status===429?'Riot 已限流，请稍后重试。':failure?'时间线服务不可用。':''
      const pending=jobs.length-logs.value.length
      collection.value=reason+'已新增或更新 '+saved+' 场，跳过 '+(logs.value.length-saved)+' 场。'+(pending?'还有 '+pending+' 场未读取。':'')
    }
  }catch{collection.value='读取中断，已保存的对局仍保留。'}
  finally{
    if(running===controller){running=undefined;collecting.value=busy.value=false;progress.value=''}
  }
}
function start() {
  if (busy.value || !riotId.value.trim()) return
  auto.value=true
  void search()
}
async function search(requested?:MatchSummary) {
  if (busy.value || !riotId.value.trim() || offline.value) return
  const fromHome=props.home && !auto.value
  const fromTraining=props.training && !auto.value
  clearTimeout(timer)
  const controller=new AbortController()
  running=controller
  busy.value=true
  relocation.value=error.value=''
  collection.value=''
  logs.value=[]
  let wait=interval
  const timeout=setTimeout(()=>controller.abort('timeout'),55000)
  try {
    const res=await fetch('/api/v1/riot/history',{
      method:'POST',headers:{'Content-Type':'application/json'},signal:controller.signal,
      body:JSON.stringify({riotId:riotId.value.trim(),queue:queue.value})
    })
    const data=await res.json()
    clearTimeout(timeout)
    if (controller.signal.aborted) return
    if (!res.ok) {
      error.value=data.error || '战绩查询失败，请稍后再试。'
      wait=delay({status:res.status,retry:Number(res.headers.get('Retry-After'))})
      return
    }
    const games:Game[]=data.games.map((g:Game)=>({
      ...g,champion:championId(g.champion),opponent:championId(g.opponent)
    }))
    result.value={games,skipped:data.skipped,snapshot:data.snapshot}
    summary.value=overview(riotId.value,queue.value,games,Date.now())
    try { sessionData().setItem(key,JSON.stringify(summary.value)) } catch {}
    last.value=new Date().toLocaleTimeString('zh-CN')
    const latest=requested?resolveMatch(requested,games):latestRift(games)
    if(requested && !latest){
      selectedId.value=''
      relocation.value='已刷新战绩，原对局不在最近列表或无法唯一匹配。请从新列表选择。'
      return
    }
    if((!auto.value && !fromTraining) || !games.some(g=>isRift(g) && g.id===selectedId.value))
      selectedId.value=latest?.id??''
    if(!auto.value){
      if(fromHome && !props.home)return
      if(fromHome) emit('navigate',7)
      if(selectedId.value && (!fromTraining || props.visible)) await selectMatch(selectedId.value)
      return
    }
    await nextTick()
    added.value=0
    const jobs=games.filter(isRift).sort((a,b)=>a.started-b.started).map(g=>reviews.value.find(r=>r.gameId===g.id))
      .filter((r):r is InstanceType<typeof Review>=>!!r).map(r=>async (signal:AbortSignal)=>{
        const failure=await r.prepare(signal)
        const row=r.sample
        if (!signal.aborted && remember.value && profile.value && eligibleSample(row,profile.value.rows,Date.now())) {
          if((await profile.value.add(row,true)).saved && !signal.aborted) added.value++
        }
        return failure
      })
    const show=(n:number)=>{progress.value='复盘检查 '+n+'/'+jobs.length}
    show(0)
    const failure=await runQueue(jobs,controller.signal,show)
    if (failure) {
      wait=delay(failure)
      error.value=wait ? '复盘遇到限流，稍后自动重试。' : '复盘鉴权失败，请检查密钥。'
    }
  } catch {
    if (!controller.signal.aborted || controller.signal.reason==='timeout')
      error.value='查询未完成，请检查本地服务或网络。'
  } finally {
    clearTimeout(timeout)
    busy.value=false
    running=undefined
    progress.value=''
    if (auto.value && wait) timer=setTimeout(()=>search(),wait)
    else auto.value=false
  }
}
</script>

<template>
  <Home v-if="home" @demo="emit('demo',$event)" v-model="riotId" :summary="summary" :busy="busy" :error="error || relocation"
    :rows="profile?.rows ?? []" :history="profile?.history ?? []" :plan="profile?.active" v-model:queue="queue" :modes="modes"
    :can-review="canAsk" :live="result?.games" @open="openSummary" @resume="openMatch"
    @search="search()" @navigate="emit('navigate',$event)" @jump="jump" />
  <div class="running" v-if="auto || background">
    <span>{{auto?'页面正在自动同步与复盘':'服务端后台任务已开启或正在收尾'}}</span>
    <button v-if="auto" @click="stop">停止自动同步</button>
    <button v-else-if="worker?.canPause" @click="worker?.pause()">暂停后台任务</button>
  </div>
  <section v-show="visible || training" class="history">
    <div v-if="offline" class="tip">
      <p>真实战绩需要本机服务。运行 riot.command 并在终端输入 Riot 密钥，再打开启动时给出的地址。</p>
      <button @click="emit('demo',0)">先用模拟战绩体验 →</button>
    </div>
    <form v-if="!offline || training" @submit.prevent="offline?localOnly=true:search()">
      <input v-model="riotId" aria-label="Riot ID" placeholder="游戏名#标签" required maxlength="129" :disabled="busy" />
      <select v-model="queue" aria-label="对局类型" :disabled="busy">
        <option :value="0">所有模式</option><option :value="420">单双排</option><option :value="440">灵活排位</option>
      </select>
      <button v-if="!offline" class="btn primary" :disabled="busy || !riotId.trim()">{{ busy ? '正在读取…' : training?'更新战绩':'复盘最近一局' }}</button>
      <button v-if="training && !summary" type="button" class="sync" :disabled="busy || !riotId.trim()" @click="localOnly=true">读取本机画像</button>
      <button v-if="collecting" type="button" class="sync" @click="stop">停止批量读取</button>
    </form>
    <small v-if="!offline">从最近 5 场亚洲赛区对局中筛选日服（JP1）。{{training?(username?'画像按登录账号和 Riot ID 分开保存。':'画像保存在当前浏览器，换账号后需重新读取。'):'默认只读取最近一场峡谷时间线，不调用付费模型。'}}</small>
    <small v-if="last || progress || auto" role="status">{{ auto?'正在自动同步 · ':'' }}{{last?'最近更新 '+last+'　':''}}{{progress}}</small>
    <p role="alert" v-if="error">{{error}}{{result?' 当前仍显示上次查询的结果。':''}}</p>
    <RoundProgress v-if="profile?.active && !profile.error" :plan="profile.active" :games="games" :selected="selectedGame"
      :training="training" :busy="busy" :issue="profile.ratingIssue" @open="openMatch" @training="emit('navigate',9)"
      @rate="(p,id,value)=>profile?.rate(p,id,value)" />
    <div v-show="training">
      <div class="tip" v-if="!summary && !localOnly">
        <h3>先留一句提醒，再练三场</h3>
        <p>复盘后保存提醒，积累三场同英雄、同位置的有效对局。开始计划后，记录新开的三场，比较同一项指标。</p>
        <button @click="emit('navigate',7)">去赛后复盘 →</button>
      </div>
      <div v-if="games.length" class="collect">
        <button class="btn" :disabled="busy || auto || reviews.some(r=>r.loading)" @click="collectGames">批量加入画像</button>
        <small>检查当前 {{games.length}} 场峡谷对局，按开局时间依次更新训练进度，不调用 DeepSeek。</small>
      </div>
      <p v-else-if="result">本次没有可加入画像的日服峡谷对局。</p>
      <div v-if="available.length && profile" class="collect">
        <button class="btn" :disabled="busy || auto" @click="importReports">导入后台记录</button>
        <small>{{riotId.trim()}} · {{modes[queue]||'所有模式'}} · 共 {{available.length}} 场。仅读取已保存的报告，按开局顺序处理。</small>
      </div>
      <small v-if="collection" role="status">{{collection}}</small>
      <ul v-if="logs.length" class="logs"><li v-for="(line,i) in logs" :key="i">{{line}}</li></ul>
      <Profile v-if="summary || localOnly" :key="riotId.trim().toLowerCase()" ref="profile" :queue="queue" :account="riotId" />
      <details class="drawer">
        <summary>待练目标与手动打卡 · {{trainingAccount || (username ? '账号通用' : '访客（含旧版共用记录）')}}</summary>
        <Training :key="trainingAccount" v-if="training" />
      </details>
    </div>
    <div v-show="visible">
      <div v-if="games.length" class="switcher">
        <label for="selected-match">当前对局</label>
        <select id="selected-match" :value="selectedId" @change="selectMatch(($event.target as HTMLSelectElement).value)">
          <option v-if="!selectedGame" disabled value="">请选择一场峡谷对局</option>
          <option v-for="g in games" :key="g.id" :value="g.id">{{date(g)}} · {{name(g.champion)}} · {{g.win?'胜':'负'}} · {{modes[g.queue]||'其他模式'}}</option>
        </select>
        <button v-if="canAsk" class="btn primary" @click="openReview">多场复盘</button>
        <button v-if="canAsk && selectedGame" class="btn" @click="ask()">追问当前对局</button>
      </div>
      <MatchFocus v-if="selectedGame" :key="selectedGame.id" :game="selectedGame" :report="activeReview?.report"
        :loading="!activeReview || activeReview.loading" :error="activeReview?.error" :sample="activeReview?.sample"
        :rows="profile?.rows??[]" :save-error="profile?.error" :plan="profile?.active" :queue="queue" :busy="busy" :can-ask="canAsk"
        @save="profile?.add($event)" @training="showTraining" @ask="ask()" @retry="activeReview?.inspect()" @locate="activeReview?.openAt($event)" />
      <div v-else-if="!offline && !result" class="tip">
        <h3>输入日服 Riot ID，先看最近一局</h3>
        <p>时间线会标出值得回看的片段。你可以核对数据，再决定是否保存下局提醒。</p>
        <button @click="emit('demo',0)">体验示例 →</button>
      </div>
      <p v-else-if="result?.games.length && !games.length">本页没有可分析的峡谷时间线。下方仍可查看结算，试试切换到单双排。</p>
      <details v-if="result && canAsk" class="drawer" ref="reviewBox">
        <summary>智能复盘与追问{{capabilities?.deepseek===false?' · 本地模式':''}}</summary>
        <ReviewAgent ref="reviewAgent" :account="riotId" @saved="conversations?.refresh()" :key="JSON.stringify([riotId,queue])" :snapshot="result.snapshot"
          :scope="result.games.map(g=>g.id).join(',')" :plan="profile?.active" :games="result.games" :saved="profile?.rows ?? []" :recall-enabled="!!profile && !profile.error && profile.choice!=='off'"
          @remember="profile?.add($event)" />
      </details>
      <ConversationList v-if="riotId.trim() && !offline" ref="conversations" :account="riotId" :games="result?.games ?? []" @resume="ask($event)" />
      <details v-if="!standalone" class="drawer">
        <summary>{{username?'页面自动同步':'自动同步与后台复盘'}}{{auto?' · 页面同步中':background?' · 后台运行中':''}}</summary>
        <label class="remember"><input type="checkbox" v-model="remember" :disabled="auto || busy || !riotId.trim()" />
          页面同步时自动加入本机画像并更新三场训练计划（含首次同步的已有对局）
        </label>
        <button v-if="!auto" type="button" class="sync" :disabled="offline || busy || background || !riotId.trim()" @click="start">开启页面同步与复盘</button>
        <small v-if="remember" role="status">每轮只收录有效且未保存的峡谷对局。本轮新增 {{added}} 场。</small>
        <small>页面同步每轮结束 3 分钟后再查，关闭或刷新页面即停止。启用云端教练时可能产生调用费用。</small>
        <Background v-if="!username" ref="worker" :account="riotId" :queue="queue" :blocked="auto || busy" :visible="visible || training" @active="background=$event" />
        <ReviewStats v-if="!username" />
      </details>
      <template v-if="result">
        <p v-if="result.skipped">有 {{ result.skipped }} 场详情缺失，未计入统计。</p>
        <p role="status" v-if="!result.games.length">没有可展示的日服对局，试试其他模式。</p>
        <h2 v-else>{{ wins }} 胜 · {{ result.games.length-wins }} 负</h2>
        <article v-for="(g,index) in result.games" :key="g.id+'/'+g.player" >
          <div>
            第{{ index+1 }}场 · <b :class="{win:g.win}">{{ g.win ? '胜利' : '失败' }}</b>　{{ modes[g.queue] || '队列 '+g.queue }}
            <small>{{ new Date(g.started).toLocaleDateString() }} · {{ Math.floor(g.seconds/60) }}分{{ g.seconds%60 }}秒</small>
          </div>
          <div class="player">
            <img v-if="hero(g.champion)" :src="icon(g.champion)" alt="" />
            <div>{{ hero(g.champion)?.name || g.champion }}<small>{{ roles[g.role] || '位置未知' }}</small></div>
          </div>
          <div>{{ g.kills }} / {{ g.deaths }} / {{ g.assists }}<small>补刀 {{ g.cs }} · {{ g.seconds ? (g.cs*60/g.seconds).toFixed(1) : '—' }} / 分</small></div>
          <div v-if="g.opponent">对位 · {{ hero(g.opponent)?.name || g.opponent }}
            <button v-if="hero(g.champion) && hero(g.opponent) && g.champion!==g.opponent"
              @click="$emit('brief',g.champion,g.opponent)">查看作战卡 →</button>
          </div>
          <Scoreboard v-if="g.roster?.[g.player]?.score" :game="g" />
          <Review ref="reviews" v-if="g.player>0 && g.player<=10" :game="g" :choice="profile && !profile.error ? profile.choice : 'off'" :samples="profile?.rows ?? []" :included="profile?.rows.some(r=>r.id===g.id && r.queue!=null)" @save-profile="profile?.add($event)" />
        </article>
      </template>
    </div>
  </section>
</template>

<style scoped>
.running{border-radius:8px;padding:8px 14px;margin:12px auto;display:flex;justify-content:space-between;align-items:center;gap:12px;background:#f8e9ca;max-width:1120px;font-size:14px}
.running button{font-weight:600}

.history{max-width:1120px;margin-inline:auto}
.switcher,.tip{margin:20px 0}
.switcher{display:flex;gap:12px;align-items:center;font-size:14px;flex-wrap:wrap}
select,.sync,form input{border:1px solid var(--line);background:white;border-radius:6px;padding:9px 12px;max-width:100%}
select{font-size:14px}
.tip{padding:22px 24px;background:#e6efeb;border-radius:10px}
.tip p{margin:6px 0 10px}.tip button{color:var(--teal);font-weight:600}
.drawer{margin:15px 0;background:#fffc;border-radius:10px;border:1px solid var(--line);padding:14px 18px}
.drawer>summary{cursor:pointer;font-weight:600}
.drawer[open]>summary{margin-bottom:16px}
.logs{font-size:14px;color:#535f66;line-height:1.8}
.btn.primary{background:var(--teal);border-radius:7px;border-color:var(--teal)}
button:disabled{cursor:not-allowed;opacity:.6}
@media(max-width:640px){form input{width:100%;flex-basis:100%}.drawer{padding:12px}.switcher{gap:5px}.switcher select{width:100%}}

.collect{margin-top:16px;display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.collect button{background:#225d56;color:white}
.collect small{margin:0}
.sync{border:1px solid var(--line);padding:8px 12px;color:var(--red)}
form,.player{display:flex;gap:12px;align-items:center}
form{flex-wrap:wrap;margin-bottom:12px}
input{border:1px solid var(--line);padding:10px;width:min(100%,300px);flex:none}
.remember{display:flex;gap:8px;align-items:center;font-size:14px;margin-bottom:6px}
.remember input{width:auto}
input:focus{border-color:var(--red)}
small{display:block;color:var(--quiet)}
p,h2{margin:20px 0}
article{display:grid;grid-template-columns:repeat(4,1fr);align-items:center;padding:18px 0;border-top:1px solid var(--line);gap:16px}
b,article > div > button,[role=alert]{color:var(--red)}
.win{color:#147263}
article > div > button{display:block;font-size:13px}
img{width:42px;border-radius:5px}
@media(max-width:760px){article{grid-template-columns:1fr 1fr;font-size:14px}}
</style>
