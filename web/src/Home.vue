<script setup lang="ts">
import {username} from './account.ts'
import {computed} from 'vue'
import {hero,icon,standalone,capabilities} from './data'
import {examples} from './demo'
import {pool} from './pool'
import {goals} from './training'
import {positions,groups,trainingFocus,historyForQueue,metricNames,actionFor,drillFor,formatMetric,average,type Plan} from './plan'
import type {Sample} from './timeline'
import {matchState,roundState} from './journey'
import {isRift,type Game} from './focus'
import {totals,type Overview} from './home'

const account=defineModel<string>({required:true})
const queue=defineModel<number>('queue',{required:true})
const offline=computed(()=>standalone || capabilities.value?.riot===false)
const props=defineProps<{summary?:Overview;live?:Game[];busy:boolean;error:string;rows:Sample[];history:Plan[];plan?:Plan;
  modes:Record<number,string>;canReview:boolean}>()
const emit=defineEmits<{open:[index:number];resume:[id:string];navigate:[view:number];demo:[index:number];search:[];jump:[target:'training'|'review']}>()
const progress=computed(()=>props.plan && roundState(props.plan,props.live??[]))
const matches=computed(()=>props.summary?.games.map((summary,i)=>{
  const live=props.live?.[i]
  return {summary,available:live?isRift(live):!offline.value,
    label:live?matchState(live,props.rows,props.plan):offline.value?'仅摘要':'重新定位'}
}))
const stats=computed(()=>totals(props.summary?.games ?? []))
const scoped=computed(()=>props.rows.filter(g=>!queue.value || g.queue===queue.value))
const reminder=computed(()=>scoped.value.find(g=>g.reminder))
const focus=computed(()=>{
  const group=groups(scoped.value)[0]
  return props.plan ?? (group && trainingFocus(group,historyForQueue(props.history,queue.value)).plan)
})
const pending=computed(()=>goals.value.filter(g=>!g.done))
const name=(id:string)=>hero(id)?.name ?? id
</script>
<template>
  <div class="home">
    <section class="banner">
      <div class="eyebrow">峡谷智库　 /　 日服 JP1</div>
      <h1>{{ summary?.account || '下一局，练什么？' }}</h1>
      <p v-if="summary">{{ modes[queue] || '所有模式' }} · {{ new Date(summary.updated).toLocaleString('zh-CN') }} 更新</p>
      <p v-else>从上一场的时间线里，找出一个值得回看的时刻。<br>带着一条提醒开下一局，三场后看变化。</p>
      <form @submit.prevent="emit('search')" v-if="!offline">
        <input v-model="account" maxlength="129" placeholder="游戏名#标签" aria-label="首页 Riot ID" required :disabled="busy">
        <select v-model="queue" aria-label="首页对局类型" :disabled="busy">
          <option :value="0">所有模式</option><option :value="420">单双排</option><option :value="440">灵活排位</option>
        </select>
        <button class="btn" :disabled="busy || !account.trim()">{{ busy?'查询中…':'复盘最近一局' }}</button>
        <button type="button" @click="emit('demo',0)">免密钥体验 →</button>
      </form>
      <div v-else class="offline">
        <button class="btn" @click="emit('demo',0)">体验一场复盘 →</button>
        <details><summary>如何复盘自己的排位？</summary>
          <p>在项目中运行 riot.command，在终端输入 Riot 密钥。打开启动时显示的本机地址，输入日服游戏名和标签。</p>
        </details>
      </div>
      <p v-if="error" role="alert">{{ error }}</p>
    </section>
    <section v-if="!summary && !focus" class="cases">
      <div class="title"><h2>用模拟战绩试一试</h2><small>无需登录 · 不写入个人记录</small></div>
      <div class="examples">
        <button v-for="(item,i) in examples" :key="item.champion" @click="emit('demo',i)">
          <span>0{{i+1}}　/　{{['单局提醒','三场对比','缺失数据'][i]}}</span>
          <b>{{item.name}} <i aria-hidden="true">↗</i></b>
          <small>{{['06:42 阵亡前，河道安全吗？','场均落后 12 刀，下一轮有改善吗？','只拿到结算数据，还能复盘什么？'][i]}}</small>
        </button>
      </div>
      <div class="shortcuts">
        <button @click="emit('navigate',9)">我的待练目标 · {{pending.length}} →</button>
        <button @click="emit('navigate',3)">英雄池 · {{pool.members.length}} →</button>
        <button @click="emit('navigate',6)">问对线教练 →</button>
      </div>
    </section>
    <div v-else class="columns">
      <section>
        <div class="title"><h2>近期战绩</h2><button v-if="live?.some(isRift)" @click="emit('navigate',7)">查看复盘 →</button></div>
        <small v-if="!live && summary?.games.length && !offline">当前是上次查询的摘要。重新定位会刷新最近战绩，仅打开能唯一匹配的峡谷对局。</small>
        <template v-if="summary?.games.length">
          <div class="metrics">
            <div>最近 {{ summary.games.length }} 场<b>{{ stats.wins }} 胜 {{ stats.losses }} 负</b></div>
            <div>胜率<b>{{ stats.rate }}%</b></div>
            <div>总 KDA<b>{{ stats.kda }}</b></div>
          </div>
          <div class="match" v-for="({summary:g,available,label},i) in matches" :key="i">
            <b :class="{win:g.win}">{{ g.win?'胜':'负' }}</b>
            <img v-if="hero(g.champion)" :src="icon(g.champion)" alt="">
            <div>{{ name(g.champion) }}<small>{{ positions[g.role] || '位置未知' }} · {{ modes[g.queue] || '其他模式' }}</small></div>
            <span>{{ g.kills }} / {{ g.deaths }} / {{ g.assists }}</span>
            <small>{{ new Date(g.started).toLocaleDateString('zh-CN') }}</small>
            <button v-if="available" :disabled="busy" :aria-label="'打开第 '+(i+1)+' 场 '+name(g.champion)+' · '+label" @click="emit('open',i)">{{label}} →</button>
            <small v-else class="unavailable">{{label}}</small>
          </div>
        </template>
        <p v-else-if="!summary">正在使用 {{account}} 的本机画像，尚未读取近期战绩。</p>
        <p v-else>当前模式没有可展示的日服对局。</p>
        <div class="coach">
          <h3>智能复盘</h3>
          <p>{{ canReview?'结合时间线和攻略，找出值得回看的关键时刻。':'查询包含召唤师峡谷对局的战绩后，可向教练提问。' }}</p>
          <button v-if="canReview" @click="emit('jump','review')">进入智能复盘 →</button>
          <button v-else @click="emit('navigate',6)">问对线教练 →</button>
        </div>
      </section>
      <section>
        <div class="title"><h2>三场训练</h2><button v-if="rows.length" @click="emit('jump','training')">画像与周报 →</button></div>
        <div v-if="reminder" class="hint">
          <b>下局提醒 · {{name(reminder.champion)}} {{positions[reminder.role]}}</b>
          <p>{{reminder.reminder}}</p>
        </div>
        <div v-if="focus" class="training">
          <b>{{ name(focus.champion) }} · {{ positions[focus.role] }}</b>
          <p>{{ metricNames[focus.metric] }} · 训练前 {{formatMetric(focus.metric,focus.baseline)}}</p>
          <p v-if="plan?.results.length===3">训练后 {{formatMetric(plan.metric,average(plan.metric,plan.results.map(r=>r.value)))}} · 本轮已完成</p>
          <p>{{ plan?drillFor(plan):actionFor(focus.metric,focus.role) }}</p>
          <div v-if="progress" class="follow">
            <b>{{progress.label}}</b>
            <button v-if="progress.next" :disabled="busy" @click="emit('resume',progress.next.id)">回看待评对局 →</button>
          </div>
          <div class="progress"><i v-for="n in 3" :key="n" :class="{filled:n<=(plan?.results.length ?? 0)}"></i></div>
          <button @click="emit('jump','training')">{{ plan?'已记录 '+plan.results.length+'/3 场 · 查看进度':'查看建议并开始训练' }} →</button>
        </div>
        <p v-else>把同英雄、同位置的 3 场有效对局加入复盘画像，即可生成训练建议。<button v-if="canReview" @click="emit('jump','training')">去批量加入 →</button></p>
        <div class="title"><h2>待练目标 · {{ pending.length }}</h2><button @click="emit('navigate',6)">对线教练 →</button></div>
        <p v-for="g in pending.slice(0,2)" :key="g.id"><b>{{ name(g.ally) }} · {{ g.topic }}</b><br>{{ g.text }}</p>
        <p v-if="!pending.length">在训练中心添加通用目标，下次开局前就能看到。</p>
        <div class="title"><h2>我的英雄池</h2><button @click="emit('navigate',3)">管理 →</button></div>
        <div class="pool">
          <img v-for="m in pool.members.slice(0,5)" :key="m.id" :src="icon(m.id)" :alt="name(m.id)" :title="name(m.id)">
          <button class="btn primary" @click="emit('navigate',pool.members.length?4:3)">{{ pool.members.length?'排位选人':'添加常玩英雄' }} →</button>
        </div>
        <small>{{username?'训练目标与英雄池保存在当前训练账号。':'待练目标按 Riot ID 保存在浏览器，英雄池由本机访客共用。'}}</small>
      </section>
    </div>
  </div>
</template>
<style scoped>
.home{margin-top:28px}
.banner{padding:clamp(24px,4vw,60px);background:linear-gradient(90deg,#101d2df5,#101d2d99 38%,transparent 90%),url(./landscape.svg) center/cover;color:white;border-radius:14px}
.eyebrow{color:#ffdda5;font-size:13px;font-weight:650}
h1{margin:12px 0 4px;font-size:clamp(29px,4vw,48px);overflow-wrap:anywhere}
form,.title,.pool,.metrics,.match,.progress{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
form{margin-top:22px}
form input,form select{border-radius:6px;background:white;color:var(--ink);padding:0 12px;max-width:100%;height:44px;border:0}
form input{min-width:140px}form select{font-size:14px}
.offline{margin-top:22px}.offline details{margin-top:12px;max-width:460px;color:#f3f2e9;font-size:14px}
summary{cursor:pointer;width:fit-content}.offline p{margin-top:8px}
.cases,.home{max-width:1120px;margin-inline:auto}
.examples{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
.examples button{text-align:left;background:white;border:1px solid var(--line);border-radius:12px;padding:20px 22px}
.examples button:hover{color:var(--teal);border-color:var(--teal)}
.examples b{display:block;font-size:19px;margin:10px 0 6px}
.examples span,.shortcuts button,.hint b{color:var(--teal)}.examples span{font-size:13px}
.examples i{float:right;font:400 20px/1.45 var(--display);color:var(--teal);background:none}
.examples small{font-size:14px}
.shortcuts{display:flex;justify-content:center;gap:10px 28px;margin:22px 0;flex-wrap:wrap}
.hint{padding:14px 18px;background:#e7f0ec;border-radius:8px;margin:12px 0}
.hint p{margin-bottom:0!important}
@media(max-width:760px){.examples{grid-template-columns:1fr;gap:10px}.examples button{padding:15px 18px}.examples b{margin:4px 0}.banner form{gap:8px}.shortcuts{justify-content:start}}
@media(max-width:480px){form input{flex-basis:100%}.banner form .btn{flex:1}}

form input:focus{outline:3px solid #ffdaa4}
button{font-size:14px;font-weight:600}
.banner button:hover{color:#ffd090}
.banner .btn{background:#ffe0ac;color:#182639;border:0;padding:10px 18px}
.banner .btn:hover{background:white;color:#192838}
.columns{display:grid;grid-template-columns:1.42fr 1fr;gap:5%;overflow-wrap:anywhere}
.title{justify-content:space-between;margin:28px 0 14px;border-bottom:1px solid var(--line);padding-bottom:10px}
h2{font-size:22px}
.title button,.coach button,.training button,.match>b{color:var(--red)}
.metrics,.training,.coach{padding:18px;background:#fff;border-radius:6px;border:1px solid var(--line)}
.metrics{justify-content:space-around;font-size:13px;color:var(--quiet)}
.metrics b{display:block;color:var(--ink);font:700 22px/1.5 var(--display)}
.match{padding:12px 4px;border-bottom:1px solid var(--line);font-weight:600;font-variant-numeric:tabular-nums}
.follow{display:flex;justify-content:space-between;flex-wrap:wrap;gap:8px;color:var(--teal)}
.match button{color:var(--teal);padding:6px 10px;border-radius:7px;background:#e8f1ed}
.match button:hover{background:#d3e9e1}
.match .win{color:#147263}
.match span{margin-left:auto}
img{height:42px;width:42px;border-radius:6px}
small{display:block;color:var(--quiet);font-weight:400}
.pool{margin-bottom:12px;gap:8px}
.progress{gap:6px;margin:16px 0 10px}
.progress i{height:6px;flex:1;border-radius:4px;background:#eeeae3}
.filled{background:#147263}
.coach{margin-top:18px}
.columns p{color:#51565e;margin:5px 0 10px}
@media(max-width:800px){.columns{display:block}.match>small:not(.unavailable){display:none}.banner{background-position:40% center}.match{gap:9px}.metrics{padding:12px;gap:8px}.metrics b{font-size:18px}}
</style>
