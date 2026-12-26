<script setup lang="ts">
import Home from './Home.vue'
import {overview,restore,type Overview} from './home'
import {eligibleSample} from './plan'
import {interval,delay,runQueue} from './sync'
import { ref, computed, nextTick, onUnmounted, watch } from 'vue'
import type {Roster} from './timeline'
import Background from './Background.vue'
import ConversationList from './ConversationList.vue'
const conversations=ref<InstanceType<typeof ConversationList>>()
const reviewAgent=ref<InstanceType<typeof ReviewAgent>>()
import ReviewStats from './ReviewStats.vue'
import ReviewAgent from './ReviewAgent.vue'
import Profile from './Profile.vue'
const profile=ref<InstanceType<typeof Profile>>()
import Scoreboard from './Scoreboard.vue'
import Review from './Review.vue'
import { hero, icon } from './data'
defineProps<{visible:boolean;home:boolean}>()
const background=ref(false)
watch(background,active=>{if(active && auto.value) stop()})
const emit=defineEmits<{navigate:[view:number];brief:[ally:string,enemy:string]}>()
type Game = {
  mapId:number; roster:Roster; id:string; player:number; rival:number; started:number; seconds:number; queue:number; champion:string; opponent:string
  role:string; win:boolean; kills:number; deaths:number; assists:number; cs:number
}
const roles:Record<string,string> = {TOP:'上路',JUNGLE:'打野',MIDDLE:'中路',BOTTOM:'下路',UTILITY:'辅助'}
const modes:Record<number,string> = {420:'单双排',440:'灵活排位',450:'极地大乱斗',400:'匹配征召',430:'匹配'}
const key='rm.home.v1'
const summary=ref<Overview>()
try { summary.value=restore(sessionStorage.getItem(key)) } catch {}
const riotId=ref(summary.value?.account ?? '')
const queue=ref(summary.value?.queue ?? 0)
const reviewBox=ref<HTMLElement>()
const trainingBox=ref<HTMLElement>()
async function jump(target:'review'|'training') {
  emit('navigate',7)
  await nextTick()
  const box=target==='review'?reviewBox.value:trainingBox.value
  box?.scrollIntoView({block:'start'})
  box?.querySelector('input')?.focus({preventScroll:true})
}
const busy = ref(false)
const error = ref('')
const result = ref<{games:Game[];skipped:number;snapshot:string}>()
const wins = computed(() => result.value?.games.filter(g=>g.win).length || 0)
const championId = (raw:string) => raw === 'FiddleSticks' ? 'Fiddlesticks' : raw
const auto=ref(false)
const remember=ref(false)
const added=ref(0)
const last=ref('')
const progress=ref('')
const collecting=ref(false)
const collection=ref('')
const reviews=ref<InstanceType<typeof Review>[]>([])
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
  remember.value=false
  added.value=0
  result.value=undefined
  summary.value=undefined
  try { sessionStorage.removeItem(key) } catch {}
  error.value=last.value=''
}
watch([riotId,queue],clear,{flush:'sync'})
async function collectGames(){
  if(busy.value || auto.value || !result.value || !profile.value) return
  const controller=new AbortController()
  running=controller
  busy.value=collecting.value=true
  collection.value=''
  let saved=0,skipped=0
  const selected=result.value.games.filter(g=>g.mapId===11 && g.player>=1 && g.player<=10)
    .sort((a,b)=>a.started-b.started)
  const jobs=selected.map(game=>async(signal:AbortSignal)=>{
    const review=reviews.value.find(r=>r.gameId===game.id)
    if(!review || !profile.value || profile.value.rows.some(r=>r.id===game.id && r.queue!=null)){
      skipped++
      return
    }
    const failed=await review.inspect()
    if(signal.aborted) return
    const row=review.sample
    if(!failed && row && eligibleSample(row,profile.value.rows.filter(g=>g.id!==row.id),Date.now())){
      profile.value.add(row)
      if(profile.value.rows.some(g=>g.id===row.id && g.queue!=null)) saved++
      else skipped++
    }else skipped++
    return failed
  })
  try{
    const failure=await runQueue(jobs,controller.signal,n=>{progress.value='读取时间线 '+n+'/'+jobs.length})
    if(running===controller){
      const reason=controller.signal.aborted?'已停止。':failure?.status===429?'Riot 已限流，请稍后重试。':failure?'时间线服务不可用。':''
      collection.value=reason+'已新增或更新 '+saved+' 场，跳过 '+skipped+' 场（已有记录、读取失败或数据不完整）。'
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
async function search() {
  if (busy.value) return
  clearTimeout(timer)
  const controller=new AbortController()
  running=controller
  busy.value=true
  error.value=''
  collection.value=''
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
    try { sessionStorage.setItem(key,JSON.stringify(summary.value)) } catch {}
    last.value=new Date().toLocaleTimeString('zh-CN')
    if (!auto.value) return
    await nextTick()
    added.value=0
    const jobs=games.filter(g=>g.mapId===11).sort((a,b)=>a.started-b.started).map(g=>reviews.value.find(r=>r.gameId===g.id))
      .filter((r):r is InstanceType<typeof Review>=>!!r).map(r=>async (signal:AbortSignal)=>{
        const failure=await r.prepare(signal)
        const row=r.sample
        if (!signal.aborted && remember.value && profile.value && eligibleSample(row,profile.value.rows,Date.now())) {
          profile.value.add(row)
          if (profile.value.rows.some(g=>g.id===row.id)) added.value++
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
    if (auto.value && wait) timer=setTimeout(search,wait)
    else auto.value=false
  }
}
</script>

<template>
  <Home v-if="home" v-model="riotId" :summary="summary" :busy="busy" :error="error"
    :rows="profile?.rows ?? []" :plan="profile?.active" :queue="queue" :modes="modes"
    :can-review="!!result?.snapshot && result.games.some(g=>g.mapId===11)"
    @search="search" @navigate="emit('navigate',$event)" @jump="jump" />
  <section v-show="visible">
    <form @submit.prevent="search">
      <input v-model="riotId" aria-label="Riot ID" placeholder="游戏名#标签" required maxlength="129" :disabled="busy" />
      <select v-model="queue" aria-label="对局类型" :disabled="busy">
        <option :value="420">单双排</option><option :value="440">灵活排位</option><option :value="0">所有模式</option>
      </select>
      <button class="btn primary" :disabled="busy || !riotId.trim()">{{ busy ? '正在查询…' : '查询战绩' }}</button>
      <button v-if="auto" type="button" class="sync" @click="stop">停止自动同步</button>
      <button v-else type="button" class="sync" :disabled="busy || background || !riotId.trim()" @click="start">开启页面同步与复盘</button>
    </form>
    <label class="remember"><input type="checkbox" v-model="remember" :disabled="auto || busy || !riotId.trim()" />
      页面同步时自动加入本机画像并更新三场训练计划（含首次同步的已有对局）
    </label>
    <small v-if="remember" role="status">每轮只收录有效且未保存的峡谷对局。本轮新增 {{ added }} 场。</small>
    <small role="status">{{ auto?'同步中 · 每轮结束 3 分钟后再查，关闭或刷新页面即停止。':'页面同步仅在本页面运行，默认不自动加入画像。' }} {{ last ? '最近更新 '+last : '' }}　{{ progress }}</small>
    <small>从所选模式最近 5 场亚洲赛区对局中筛选日服（JP1）。首次使用请运行 riot.command，密钥只在终端输入。</small>
    <ReviewStats />
    <ConversationList v-if="riotId.trim()" ref="conversations" :account="riotId" :games="result?.games ?? []"
      @resume="reviewAgent?.resume($event)" />
    <Background :account="riotId" :queue="queue" :blocked="auto || busy" :visible="visible" @active="background=$event" />
    <p role="alert" v-if="error">{{ error }}</p>
    <div v-if="summary" ref="trainingBox">
      <div v-if="result?.games.some(g=>g.mapId===11)" class="collect">
        <button v-if="collecting" class="btn" @click="stop">停止批量读取</button>
        <button v-else class="btn" :disabled="busy || auto" @click="collectGames">批量加入画像</button>
        <small>读取本页峡谷对局的时间线，补齐旧记录并更新训练进度。仅保存在本浏览器，不调用 DeepSeek。</small>
        <small v-if="collection" role="status">{{collection}}</small>
      </div>
      <Profile ref="profile" :queue="queue" :account="riotId" />
    </div>
    <div ref="reviewBox" v-if="result">
      <ReviewAgent ref="reviewAgent" :account="riotId" @saved="conversations?.refresh()" v-if="result.snapshot && result.games.some(g=>g.mapId===11)" :key="JSON.stringify([riotId,queue])" :snapshot="result.snapshot"
        :scope="result.games.map(g=>g.id).join(',')" :plan="profile?.active" :games="result.games" :saved="profile?.rows ?? []"
        @remember="profile?.add($event)" />
    </div>

    <template v-if="result">
      <p v-if="result.skipped">有 {{ result.skipped }} 场详情缺失，未计入统计。</p>
      <p role="status" v-if="!result.games.length">没有可展示的日服对局，试试其他模式。</p>
      <h2 v-else>{{ wins }} 胜 · {{ result.games.length-wins }} 负</h2>
      <article v-for="(g,index) in result.games" :key="g.id">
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
        <Review ref="reviews" v-if="g.player>0 && g.player<=10" :game="g" :samples="profile?.rows ?? []" :included="profile?.rows.some(r=>r.id===g.id && r.queue!=null)" @save-profile="profile?.add($event)" />
      </article>
    </template>
  </section>
</template>

<style scoped>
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
