<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import MatchFeedback from './MatchFeedback.vue'
import TrainingComparison from './TrainingComparison.vue'
import {hero} from './data'
import {historyForQueue,formatDelta,groups,positions,actionFor,drillFor,formatMetric,metricNames,
  baselineFor,performance,startPlan,average,completedTrend,recommendationOutcomesFor,trainingFocus,trainingActionsFor,trainingProfileFor,counted,recommendationFor,recommendationFeedbackSnapshot,type Plan,type Metric} from './plan'
import type {Sample} from './timeline'
import type {Goal} from './training'

const props=defineProps<{rows:Sample[];filter:string;plan?:Plan;history:Plan[];queue:number;goals:Goal[]}>()
const emit=defineEmits<{rate:[expected:Plan,id:string,executed?:boolean];start:[request:Plan];end:[expected:Plan,feedback?:{attempts:number;executed:number;capturedAt:number}];check:[expected:Plan,checked:string[]]}>()
const choices=computed(()=>groups(props.rows,props.filter))
const selected=ref('')
const custom=ref<Metric>()
const groupId=(g:{champion:string;role:string})=>g.champion+'/'+g.role
const label=(g:{champion:string;role:string})=>(hero(g.champion)?.name || g.champion)+' · '+positions[g.role]
const mode=(q?:number)=>q===420?'单双排':q===440?'灵活排位':'所有模式'
const group=computed(()=>choices.value.find(g=>groupId(g)===selected.value) ?? choices.value[0])
const profile=computed(()=>performance(group.value?.games??[]))
const visibleHistory=computed(()=>historyForQueue(props.history,props.queue).filter(h=>
  group.value ? h.champion===group.value.champion && h.role===group.value.role :
    !props.filter || h.champion===props.filter))
const trend=computed(()=>group.value?completedTrend(visibleHistory.value,group.value.champion,group.value.role):[])
const trainingProfile=computed(()=>group.value?trainingProfileFor(visibleHistory.value,group.value.champion,group.value.role):[])
const recommendationOutcomes=computed(()=>group.value?recommendationOutcomesFor(visibleHistory.value,group.value.champion,group.value.role):[])
const selectedLabel=computed(()=>group.value?label(group.value):'当前英雄')
const focusDecision=computed(()=>group.value?trainingFocus(group.value,visibleHistory.value):undefined)
const suggestion=computed(()=>focusDecision.value?.plan)
const actions=computed(()=>current.value?trainingActionsFor(current.value.metric,current.value.role):[])
const checkedActions=computed(()=>new Set(props.plan?.checkedActions??[]))
function toggleAction(id:string,event:Event){
  const p=props.plan
  if(!p)return
  const checked=(event.target as HTMLInputElement).checked
  const next=new Set(p.checkedActions??[])
  if(checked)next.add(id);else next.delete(id)
  emit('check',p,[...next])
}
watch(()=>[group.value && groupId(group.value),props.queue],()=>{custom.value=undefined})
const current=computed(()=>props.plan ?? (group.value && custom.value && baselineFor(group.value,custom.value) || suggestion.value))
const after=(p:Plan)=>average(p.metric,p.results.map(r=>r.value))
const compare=(p:Plan)=>after(p)>p.baseline?'提高':after(p)===p.baseline?'持平':'下降'
function start(alternate=false) {
  if(!current.value || !group.value || props.plan) return
  const next=startPlan(group.value,current.value.metric,props.queue,Date.now())
  if(next) {
    if(alternate && !custom.value && focusDecision.value?.alternative){
      emit('start',{...next,drill:focusDecision.value.alternative.detail})
      return
    }
    const recommendation=recommendationFor(props.goals,next)
    emit('start',{...next,...(recommendation?{recommendation}:{})})
  }
}
function end() {
  const p=props.plan
  if(!p || (p.results.length!==3 && !confirm('清除本轮计划和进度？已加入画像的对局会保留。')))return
  custom.value=undefined
  const goal=p.recommendation && props.goals.find(g=>g.id===p.recommendation?.id)
  const feedback=p.results.length===3
    ? recommendationFeedbackSnapshot(goal,p.recommendation?.id,Date.now()) : undefined
  emit('end',p,feedback)
}
function selectRole(champion:string,role:string){
  selected.value=groupId({champion,role})
  custom.value=undefined
}
defineExpose({selectRole})
</script>

<template>
  <section class="coach">
    <div class="group-heading">
      <h3>三场训练</h3>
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
        <small>旧画像缺少新指标时，可在赛后复盘中重新加入。推荐优先看最近三场中至少两场早期阵亡、至少两场资源前阵亡、平均落后至少 8 刀、经济落后、参团率低于 40%。阈值是训练建议，辅助不推荐补刀或经济训练。</small>
      </details>
    </template>
    <div v-if="current" class="practice">
      <small>{{plan?(plan.results.length===3?'本轮已完成':'训练进行中'):custom && custom!==suggestion?.metric?'自选目标':'推荐目标'}} · {{label(current)}} · {{mode(plan?plan.queue:queue)}}</small>
      <h3>{{metricNames[current.metric]}} · 训练前 {{formatMetric(current.metric,current.baseline)}}</h3>
      <p v-if="!plan?.recommendation">{{plan?drillFor(plan):actionFor(current.metric,current.role)}}</p>
      <div v-if="plan" class="action-checklist">
        <b>本轮训练动作 · {{checkedActions.size}} / {{actions.length}} 已自评完成</b>
        <small>按实际对局情况勾选；这是玩家自评，不会从战绩数据自动推断执行情况。</small>
        <label v-for="action in actions" :key="action.id" class="action-item">
          <input type="checkbox" :checked="checkedActions.has(action.id)" @change="toggleAction(action.id,$event)">
          <span><strong>{{action.title}}</strong><small>{{action.detail}}</small><small>赛后核对：{{action.review}}</small></span>
        </label>
      </div>
      <div v-if="plan?.recommendation" class="linked-recommendation">
        <small>本轮关联复盘建议 · {{plan?.recommendation.topic}}</small>
        <p>{{plan.recommendation.text}}</p>
      </div>
      <template v-if="plan">
        <TrainingComparison :plan="plan"/>
        <small>按开局时间选最早三场。未评分时补录较早对局会替换最晚一场，满三场且已有执行反馈后锁定名单。</small>
        <MatchFeedback v-if="plan.results.length" :plan="plan" editable @rate="(p,id,value)=>emit('rate',p,id,value)" />
        <small v-if="plan.results.length<3">只计入计划开始后新开的同英雄、同位置、符合计划模式且指标有效的对局。打完后更新战绩，再将新对局加入画像。</small>
        <small v-if="plan.queue && queue && plan.queue!==queue">本轮仅统计{{mode(plan.queue)}}，当前查询的模式不会计入本轮。</small>
        <button class="btn" @click="end">{{plan.results.length===3?'归档本轮并查看新建议':'取消计划'}}</button>
      </template>
      <template v-else>
        <template v-if="!custom && focusDecision">
          <small class="focus-reason">{{focusDecision.reason}}</small>
          <small v-if="focusDecision.followUp">{{focusDecision.followUp}}</small>
          <details v-if="focusDecision.memory.some(m=>m.rounds)">
            <summary>历史记录如何影响推荐？</summary>
            <small v-if="focusDecision.baselineMetric">仅看近期三场会推荐{{metricNames[focusDecision.baselineMetric]}}。</small>
            <small v-for="m in focusDecision.memory" :key="m.metric">
              {{metricNames[m.metric]}} · {{m.rounds}} 轮中 {{m.declined}} 轮下降 ·
              {{m.eligible?'参与优先级排序':'沿用近期表现'}}
            </small>
            <small>每项最多看 90 天内最近三轮，每过 30 天权重减半。三轮总权重至少为 1.5，且至少两轮下降、下降轮次权重过半时，才提高优先级。自评只用于提示练习动作。</small>
          </details>
        </template>
        <button class="btn primary" @click="start()">开始三场训练</button>
        <button v-if="!custom && focusDecision?.alternative" class="btn" @click="start(true)">改练「{{focusDecision.alternative.title}}」并开始</button>
        <button v-if="custom" @click="custom=undefined">恢复推荐</button>
        <small>可以点击上方有三场完整数据的个人指标更换目标。</small>
      </template>
    </div>
    <p v-else>还需加入 {{3-(group?.games.length??0)}} 场{{group?label(group):'同英雄、同位置'}}且有 10 分钟数据的对局，才能生成计划。</p>
    <details v-if="visibleHistory.length">
      <summary>已完成的训练 · {{visibleHistory.length}} 轮 · {{mode(queue)}}</summary>
      <div v-if="trainingProfile.length" class="longitudinal">
        <b>{{selectedLabel}} · 长期训练画像</b>
        <small>只分析已完成的三场训练。至少积累三轮才判断趋势；每项指标独立比较，不混合不同单位。结论描述训练前后变化，不代表训练导致变化。</small>
        <div v-for="item in trainingProfile" :key="item.metric" class="trend-row">
          <span>{{metricNames[item.metric]}}</span>
          <strong>{{item.status==='needs_attention'?'反复下降':item.status==='improving'?'近期改善':item.status==='stable'?'近期稳定':item.status==='fluctuating'?'表现波动':'继续积累数据'}}</strong>
          <small>{{item.rounds}} 轮 · 改善 {{item.improved}} · 持平 {{item.unchanged}} · 下降 {{item.declined}}</small>
          <small v-if="item.rounds>=3">最近三轮平均变化 {{formatDelta(item.metric,item.recentDelta)}} · 全部轮次平均变化 {{formatDelta(item.metric,item.averageDelta)}}</small>
          <small v-else>还需 {{3-item.rounds}} 轮完整训练，才显示趋势判断。</small>
        </div>
      </div>
      <div v-if="trend.length" class="longitudinal">
        <b>{{selectedLabel}} · 跨轮表现</b>
        <small>只合并当前保留历史中同英雄、同位置、同指标且完整完成的三场计划。每轮等权统计；改善表示指标数值向好，不代表训练造成了变化。</small>
        <div v-for="item in trend" :key="item.metric" class="trend-row">
          <span>{{metricNames[item.metric]}}</span>
          <strong v-if="counted(item.metric)">{{item.before.toFixed(1)}}/3 → {{item.after.toFixed(1)}}/3</strong>
          <strong v-else>{{formatMetric(item.metric,item.before)}} → {{formatMetric(item.metric,item.after)}}</strong>
          <small>{{item.rounds}} 轮 · 改善 {{item.improved}} · 持平 {{item.unchanged}} · 下降 {{item.declined}} · 最近一轮 {{item.lastDelta>0?'改善':item.lastDelta<0?'下降':'持平'}}</small>
        </div>
      </div>
      <p v-else>当前英雄与位置还没有完成过训练计划。</p>
      <div v-if="recommendationOutcomes.length" class="longitudinal">
        <b>复盘建议效果记录</b>
        <small>只统计关联了复盘建议且完成三场的训练轮次；按建议主题和指标分别汇总。改善次数是训练前后观察结果，不代表建议造成了变化。</small>
        <div v-for="item in recommendationOutcomes" :key="item.topic+'/'+item.metric" class="trend-row">
          <span>{{item.topic}} · {{metricNames[item.metric]}}</span>
          <strong>{{item.improved}} 改善 / {{item.unchanged}} 持平 / {{item.declined}} 下降</strong>
          <small>{{item.rounds}} 轮 · 平均变化 {{formatDelta(item.metric,item.averageDelta)}}</small>
          <small v-if="item.recommendations">
            {{item.feedbackRecommendations}} / {{item.recommendations}} 条建议有自评记录（每条取最近一次归档快照） ·
            {{item.executionRate==null?'暂无执行率':'建议累计自评执行率 '+item.executionRate+'%'}}
            （{{item.executed}} / {{item.attempts}} 次）
          </small>
          <small v-else>尚无可用的执行反馈快照</small>
          <small v-if="item.rounds<3">样本较少，仅供个人回顾，不作建议优劣判断。</small>
        </div>
      </div>
      <details>
        <summary>查看每轮记录</summary>
        <div v-for="h in visibleHistory" :key="h.start" class="history-row">
          <p>{{new Date(h.start).toLocaleDateString()}} · {{label(h)}} · {{mode(h.queue)}} · {{metricNames[h.metric]}}　{{formatMetric(h.metric,h.baseline)}} → {{formatMetric(h.metric,after(h))}}（{{compare(h)}}）</p>
          <MatchFeedback v-if="h.results.some(r=>r.executed!==undefined)" :plan="h" />
          <small v-if="h.recommendation">关联建议 · {{h.recommendation.topic}}：{{h.recommendation.text}}</small>
          <small v-if="h.recommendation?.feedback">
            归档时待练清单累计自评执行 {{h.recommendation.feedback.executed}} / {{h.recommendation.feedback.attempts}} 次
            <template v-if="h.recommendation.feedback.attempts">（{{Math.round(100*h.recommendation.feedback.executed/h.recommendation.feedback.attempts)}}%）</template>
            · {{new Date(h.recommendation.feedback.capturedAt).toLocaleDateString()}} 截止
          </small>
          <small v-else-if="h.recommendation">归档时没有可用的自评记录快照</small>
        </div>
      </details>
    </details>
  </section>
</template>
<style scoped>
.coach{margin-top:16px;border-top:1px solid var(--line);padding-top:14px;font-size:14px;line-height:1.65}
.group-heading{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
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
.longitudinal{margin:12px 0;padding:12px;border:1px solid var(--line);border-radius:6px}
.trend-row{display:grid;grid-template-columns:minmax(130px,1fr) auto;gap:4px 12px;padding:9px 0;border-top:1px solid var(--line);font-size:13px}
.trend-row strong{font-variant-numeric:tabular-nums}
.trend-row small{grid-column:1/-1}
.practice button{margin:8px 12px 6px 0}
.action-checklist{margin:12px 0;padding:12px;border:1px solid var(--line);border-radius:8px}.action-item{display:flex;gap:10px;align-items:flex-start;padding:9px 0;border-top:1px solid var(--line)}.action-item input{margin-top:4px;flex:none}.action-item span{display:grid;gap:3px}.action-item small{display:block;color:var(--quiet)}.linked-recommendation{margin:10px 0;padding:10px 12px;border:1px solid var(--line);border-radius:6px}
.linked-recommendation p{margin:4px 0}
.history-row{padding:8px 0;border-top:1px solid var(--line)}
.history-row p{margin:2px 0}
@media(max-width:640px){.tiles{grid-template-columns:repeat(2,minmax(0,1fr))}.tiles>*{padding:8px}}
</style>
