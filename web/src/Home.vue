<script setup lang="ts">
import {computed} from 'vue'
import {hero,icon} from './data'
import {pool} from './pool'
import {goals} from './training'
import {positions,groups,recommend,metricNames,actionFor,formatMetric,average,type Plan} from './plan'
import type {Sample} from './timeline'
import {totals,type Overview} from './home'

const account=defineModel<string>({required:true})
const props=defineProps<{summary?:Overview;busy:boolean;error:string;rows:Sample[];plan?:Plan;
  queue:number;modes:Record<number,string>;canReview:boolean}>()
const emit=defineEmits<{navigate:[view:number];search:[];jump:[target:'training'|'review']}>()
const stats=computed(()=>totals(props.summary?.games ?? []))
const focus=computed(()=>{
  const group=groups(props.rows.filter(g=>!props.queue || g.queue===props.queue))[0]
  return props.plan ?? (group && recommend(group))
})
const pending=computed(()=>goals.value.filter(g=>!g.done))
const name=(id:string)=>hero(id)?.name ?? id
</script>
<template>
  <div class="home">
    <section class="banner">
      <div class="eyebrow">RIFTMIND　 /　 JP1</div>
      <h1>{{ summary?.account || '我的峡谷主页' }}</h1>
      <p v-if="summary">{{ modes[queue] || '所有模式' }} · {{ new Date(summary.updated).toLocaleString('zh-CN') }} 更新</p>
      <p v-else>查询日服战绩，查看最近表现和下一场训练目标。</p>
      <form @submit.prevent="emit('search')">
        <input v-if="!summary" v-model="account" maxlength="129" placeholder="游戏名#标签" aria-label="首页 Riot ID" required :disabled="busy">
        <button class="btn" :disabled="busy || !account.trim()">{{ busy?'查询中…':summary?'更新战绩':'查询战绩' }}</button>
        <button type="button" @click="emit('navigate',7)">{{ summary?'切换账号或模式':'选择模式' }} →</button>
      </form>
      <p v-if="error" role="alert">{{ error }}</p>
    </section>
    <div class="columns">
      <section>
        <div class="title"><h2>近期战绩</h2><button @click="emit('navigate',7)">日服战绩 →</button></div>
        <template v-if="summary?.games.length">
          <div class="metrics">
            <div>最近 {{ summary.games.length }} 场<b>{{ stats.wins }} 胜 {{ stats.losses }} 负</b></div>
            <div>胜率<b>{{ stats.rate }}%</b></div>
            <div>总 KDA<b>{{ stats.kda }}</b></div>
          </div>
          <div class="match" v-for="(g,i) in summary.games" :key="i">
            <b :class="{win:g.win}">{{ g.win?'胜':'负' }}</b>
            <img v-if="hero(g.champion)" :src="icon(g.champion)" alt="">
            <div>{{ name(g.champion) }}<small>{{ positions[g.role] || '位置未知' }} · {{ modes[g.queue] || '其他模式' }}</small></div>
            <span>{{ g.kills }} / {{ g.deaths }} / {{ g.assists }}</span>
            <small>{{ new Date(g.started).toLocaleDateString('zh-CN') }}</small>
          </div>
        </template>
        <p v-else>{{ summary?'当前模式没有可展示的日服对局。':'查询后在这里查看最近至多 5 场日服对局。' }}</p>
        <div class="coach">
          <h3>智能复盘</h3>
          <p>{{ canReview?'结合时间线和攻略，找出值得回看的关键时刻。':'查询包含召唤师峡谷对局的战绩后，可向教练提问。' }}</p>
          <button v-if="canReview" @click="emit('jump','review')">进入智能复盘 →</button>
          <button v-else @click="emit('navigate',6)">问对线教练 →</button>
        </div>
      </section>
      <section>
        <div class="title"><h2>三场训练</h2><button v-if="rows.length" @click="emit('jump','training')">画像与周报 →</button></div>
        <div v-if="focus" class="training">
          <b>{{ name(focus.champion) }} · {{ positions[focus.role] }}</b>
          <p>{{ metricNames[focus.metric] }} · 训练前 {{formatMetric(focus.metric,focus.baseline)}}</p>
          <p v-if="plan?.results.length===3">训练后 {{formatMetric(plan.metric,average(plan.metric,plan.results.map(r=>r.value)))}} · 本轮已完成</p>
          <p v-else>{{ actionFor(focus.metric,focus.role) }}</p>
          <div class="progress"><i v-for="n in 3" :key="n" :class="{filled:n<=(plan?.results.length ?? 0)}"></i></div>
          <button @click="emit('jump','training')">{{ plan?'已记录 '+plan.results.length+'/3 场 · 查看进度':'查看建议并开始训练' }} →</button>
        </div>
        <p v-else>把同英雄、同位置的 3 场有效对局加入复盘画像，即可生成训练建议。<button v-if="canReview" @click="emit('jump','training')">去批量加入 →</button></p>
        <div class="title"><h2>待练目标 · {{ pending.length }}</h2><button @click="emit('navigate',6)">对线教练 →</button></div>
        <p v-for="g in pending.slice(0,2)" :key="g.id"><b>{{ name(g.ally) }} · {{ g.topic }}</b><br>{{ g.text }}</p>
        <p v-if="!pending.length">从对线教练或单局复盘中保存一条练习，下次开局前就能看到。</p>
        <div class="title"><h2>我的英雄池</h2><button @click="emit('navigate',3)">管理 →</button></div>
        <div class="pool">
          <img v-for="m in pool.members.slice(0,5)" :key="m.id" :src="icon(m.id)" :alt="name(m.id)" :title="name(m.id)">
          <button class="btn primary" @click="emit('navigate',pool.members.length?4:3)">{{ pool.members.length?'排位选人':'添加常玩英雄' }} →</button>
        </div>
        <small>待练目标与英雄池由本浏览器各账号共用。</small>
      </section>
    </div>
  </div>
</template>
<style scoped>
.home{margin-top:28px}
.banner{padding:clamp(24px,4vw,60px);background:linear-gradient(90deg,#101d2df5,#101d2d99 38%,transparent 80%),url(./landscape.svg) center/cover;color:white;border-radius:8px}
.eyebrow{color:#ffdda5;font-size:12px}
h1{margin:12px 0 4px;font-size:clamp(29px,4vw,48px);overflow-wrap:anywhere}
form,.title,.pool,.metrics,.match,.progress{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
form{margin-top:22px}
form input{border-radius:4px;background:white;padding:11px 14px;max-width:100%}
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
.match .win{color:#147263}
.match span{margin-left:auto}
img{height:42px;width:42px;border-radius:6px}
small{display:block;color:var(--quiet);font-weight:400}
.pool{margin-bottom:12px;gap:8px}
.progress{gap:6px;margin:16px 0 10px}
i{height:6px;flex:1;border-radius:4px;background:#eeeae3}
.filled{background:#147263}
.coach{margin-top:18px}
.columns p{color:#51565e;margin:5px 0 10px}
@media(max-width:800px){.columns{display:block}.match>small{display:none}.banner{background-position:40% center}.match{gap:9px}.metrics{padding:12px;gap:8px}.metrics b{font-size:18px}}
</style>
