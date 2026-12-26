<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {hero} from './data'
import {groups,positions,recommend,track,validPlan,actionFor,formatMetric,metricNames,
  baselineFor,performance,counted,average,type Plan,type Metric} from './plan'
import type {Sample} from './timeline'

const props=defineProps<{rows:Sample[];filter:string;storageKey:string;queue:number}>()
const plan=ref<Plan>()
const history=ref<Plan[]>([])
const error=ref(false)
const choices=computed(()=>groups(props.rows,props.filter))
const selected=ref('')
const custom=ref<Metric>()
const groupId=(g:{champion:string;role:string})=>g.champion+'/'+g.role
const label=(g:{champion:string;role:string})=>(hero(g.champion)?.name || g.champion)+' · '+positions[g.role]
const mode=(q?:number)=>q===420?'单双排':q===440?'灵活排位':'所有模式'
const group=computed(()=>choices.value.find(g=>groupId(g)===selected.value) ?? choices.value[0])
const profile=computed(()=>performance(group.value?.games??[]))
const suggestion=computed(()=>group.value && recommend(group.value))
watch(()=>[group.value && groupId(group.value),props.queue],()=>{custom.value=undefined})
const current=computed(()=>plan.value ?? (group.value && custom.value && baselineFor(group.value,custom.value) || suggestion.value))
const after=(p:Plan)=>average(p.metric,p.results.map(r=>r.value))
const compare=(p:Plan)=>after(p)>p.baseline?'提高':after(p)===p.baseline?'持平':'下降'
const historyKey=props.storageKey+'.history'
function persist(next?:Plan) {
  try {
    if (next) localStorage.setItem(props.storageKey,JSON.stringify(next))
    else localStorage.removeItem(props.storageKey)
    plan.value=next
    error.value=false
  } catch {error.value=true}
}
function start() {
  if(current.value && !plan.value) persist({...current.value,queue:props.queue,start:Date.now(),results:[]})
}
function end() {
  const p=plan.value
  if(p?.results.length===3){
    try {
      const next=[p,...history.value.filter(h=>h.start!==p.start)].slice(0,12)
      localStorage.setItem(historyKey,JSON.stringify(next))
      history.value=next
    }catch{error.value=true;return}
  }else if(!confirm('清除本轮计划和进度？已加入画像的对局会保留。')) return
  custom.value=undefined
  persist()
}
function record(row:Sample) {
  if (!plan.value) return
  const next=track(plan.value,row)
  if (next!==plan.value) persist(next)
}
try {
  const saved=JSON.parse(localStorage.getItem(historyKey) || '[]')
  if(Array.isArray(saved)) history.value=saved.filter((p:unknown)=>validPlan(p) && p.results.length===3).slice(0,12)
  const raw=localStorage.getItem(props.storageKey)
  if(raw){
    const active=JSON.parse(raw)
    if(validPlan(active)){
      plan.value=active
      for(const row of [...props.rows].reverse()) record(row)
    }else error.value=true
  }
}catch{error.value=true}
defineExpose({record,plan})
</script>

<template>
  <section class="coach">
    <div class="heading">
      <h3>排位教练</h3>
      <select v-if="choices.length" :value="groupId(group)" aria-label="训练英雄与位置"
        @change="selected=($event.target as HTMLSelectElement).value">
        <option v-for="g in choices" :key="groupId(g)" :value="groupId(g)">{{ label(g) }} · {{ g.games.length }} 场</option>
      </select>
      <small>{{mode(queue)}} · 最近 {{Math.min(group?.games.length??0,3)}} 场</small>
    </div>
    <template v-if="group">
      <div class="tiles">
        <button v-for="d in profile.dimensions" :key="d.metric" type="button"
          :disabled="!!plan || !baselineFor(group,d.metric)" :aria-pressed="current?.metric===d.metric && current.role===group.role && current.champion===group.champion"
          @click="custom=d.metric">
          {{metricNames[d.metric]}}<b>{{d.value}}</b>
          <small v-if="d.prior">此前三场 {{d.prior}}</small>
          <small v-else>{{d.count}} 场有效{{group.role==='UTILITY' && ['cs','gold'].includes(d.metric)?' · 仅参考':''}}</small>
        </button>
        <div>我方史诗野怪占比<b>{{profile.total?Math.round(100*profile.won/profile.total)+'%':'暂无数据'}}</b>
          <small>{{profile.total?profile.won+' / '+profile.total+' 次 · '+profile.known+' 场':'暂无归属记录'}}</small>
        </div>
      </div>
      <details><summary>指标怎么算？</summary>
        <small>经济和补刀差取 10 分钟采样，按本人减同位置对手计算。参团率取每场（击杀＋助攻）除以全队击杀，再求平均。队伍零击杀或缺数据时跳过。</small>
        <small>只计归属明确的史诗野怪击杀事件，巢虫逐只计数。资源前零阵亡指该局所有这些事件前 60 秒内你都没有阵亡。时间先后不能证明你是否参团或导致丢资源。</small>
        <small>旧画像缺少新指标时可在下方单局复盘中重新加入。推荐优先看最近三场中至少两场早期阵亡、至少两场资源前阵亡、平均落后至少 8 刀、经济落后、参团率低于 40%。阈值是训练建议，辅助不推荐补刀或经济训练。</small>
      </details>
    </template>
    <p v-if="error" role="alert">本机计划读写失败，请检查浏览器存储。<button @click="end">处理当前计划</button></p>
    <div v-else-if="current" class="practice">
      <small>{{plan?'训练进行中':custom && custom!==suggestion?.metric?'自选目标':'推荐目标'}} · {{label(current)}} · {{mode(plan?plan.queue:queue)}}</small>
      <h3>{{metricNames[current.metric]}} · 训练前 {{formatMetric(current.metric,current.baseline)}}</h3>
      <p>{{actionFor(current.metric,current.role)}}</p>
      <template v-if="plan">
        <div class="rounds">
          <span v-for="(r,i) in plan.results" :key="r.id">第 {{i+1}} 场 · {{counted(plan.metric)?r.value?'零阵亡':'有阵亡':formatMetric(plan.metric,r.value)}}</span>
          <span v-for="n in 3-plan.results.length" :key="n">待记录</span>
        </div>
        <p v-if="plan.results.length===3" role="status">训练后 {{formatMetric(plan.metric,after(plan))}} · {{compare(plan)}}。仅比较两组三场，不能据此判断长期水平。</p>
        <small v-else>已记录 {{plan.results.length}}/3 场。将开始后新开的同英雄、同位置、符合计划模式且指标有效的对局加入画像。</small>
        <button class="btn" @click="end">{{plan.results.length===3?'归档本轮并查看新建议':'取消计划'}}</button>
      </template>
      <template v-else>
        <button class="btn primary" @click="start">开始三场训练</button>
        <button v-if="custom" @click="custom=undefined">恢复推荐</button>
        <small>可以点击上方有三场完整数据的个人指标更换目标。</small>
      </template>
    </div>
    <p v-else>还需加入 {{3-(group?.games.length??0)}} 场同英雄、同位置且有 10 分钟数据的对局，才能生成计划。</p>
    <details v-if="history.length">
      <summary>已完成的训练 · {{history.length}} 轮</summary>
      <p v-for="h in history" :key="h.start">{{new Date(h.start).toLocaleDateString()}} · {{label(h)}} · {{mode(h.queue)}} · {{metricNames[h.metric]}}　{{formatMetric(h.metric,h.baseline)}} → {{formatMetric(h.metric,after(h))}}（{{compare(h)}}）</p>
    </details>
  </section>
</template>
<style scoped>
.coach{margin-top:16px;border-top:1px solid var(--line);padding-top:14px;font-size:14px;line-height:1.65}
.heading,.rounds{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
h3,p{margin:6px 0}
select{max-width:100%;background:white;padding:5px}
.tiles{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin:12px 0}
.tiles>*{text-align:left;background:white;padding:12px;border:1px solid var(--line);border-radius:6px;font-size:13px;color:var(--ink);opacity:1}
.tiles button:disabled{cursor:default}
.tiles button[aria-pressed=true],.tiles button:enabled:hover{border-color:#24665a;background:#eff7f3}
.tiles b{display:block;font-size:21px;color:#225d56;font-variant-numeric:tabular-nums}
small{display:block;color:var(--quiet)}
summary{cursor:pointer;color:var(--red)}
.practice{padding:14px 16px;margin:12px 0;background:var(--paper);border-left:3px solid #225d56}
.practice button{margin:8px 12px 6px 0}
.rounds span{background:white;padding:5px 10px;border-radius:4px}
@media(max-width:640px){.tiles{grid-template-columns:repeat(2,minmax(0,1fr))}.tiles>*{padding:8px}}
</style>
