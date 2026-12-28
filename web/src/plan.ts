import type { Sample } from './timeline'

export const positions:Record<string,string> = {
  TOP:'上路',JUNGLE:'打野',MIDDLE:'中路',BOTTOM:'下路',UTILITY:'辅助'
}
export const metricNames={safe:'前 10 分钟零阵亡',gold:'10 分钟对位经济差',cs:'10 分钟对位补刀差',
  kp:'参团率',ready:'资源争夺前 60 秒零阵亡'}
export type Metric=keyof typeof metricNames
export const counted=(metric:Metric)=>metric==='safe'||metric==='ready'
export function formatMetric(metric:Metric,n:number){
  if(counted(metric)) return n+'/3 场'
  if(metric==='kp') return n+'%'
  return (n>0?'+':'')+n+(metric==='gold'?' 金':' 刀')
}
export function valueOfGame(g:Sample,m:Metric):number|null{
  if(!g.hasTen && g.gap==null) return null
  if(m==='safe') return Number(!g.early)
  if(m==='ready') return (g.objectives??0)>0 && typeof g.exposed==='boolean'?Number(!g.exposed):null
  const n=m==='kp'?g.kp:m==='cs'?g.csDiff:g.gap
  return n!=null && Number.isInteger(n) && (m!=='kp'||(n>=0&&n<=100))?n:null
}
export function average(m:Metric,values:number[]){
  const total=values.reduce((a,b)=>a+b,0)
  return counted(m)?total:Math.round(total/values.length)
}
export type TrainingAction = {id:string;title:string;detail:string;review:string}

/** Curated practice steps with a player self-review prompt; not inferred telemetry. */
export function trainingActionsFor(metric:Metric,role:string):TrainingAction[] {
  if(metric==='safe') return [
    {id:'safe-route',title:'开局前确认安全路线',detail:role==='JUNGLE'?'根据双方打野常见开野路线，先想好被入侵时的撤退方向。':'观察敌方打野可能出现的位置，避免无视野压线。',review:'第一次阵亡前是否忽略了敌方打野位置？'},
    {id:'safe-exit',title:'没有信息时保留退路',detail:'敌方关键位置消失时，不为了补刀、换血或争夺小目标走进无视野区域。',review:'是否有一次在缺少敌方信息时仍继续向前？'},
    {id:'safe-review',title:'复盘前 10 分钟第一次阵亡',detail:'记录阵亡前的位置、兵线或野区路线，以及当时可用的撤退选择。',review:'这次阵亡是否可以通过提前后撤避免？'}
  ]
  if(metric==='ready') return [
    {id:'ready-reset',title:'资源刷新前约 60 秒补给',detail:'提前处理手头路线并回城补给，避免资源刷新时状态不佳。',review:'是否在资源刷新前及时补给？'},
    {id:'ready-lane',title:'先确认邻近路线能否支援',detail:'观察两条邻近边路的兵线和队友位置，无法先到就不主动接团。',review:'进入河道前，队友是否真的能先到？'},
    {id:'ready-vision',title:'和队友一起布置视野',detail:'优先跟随队友进入河道，不独自探草或脸探未确认区域。',review:'是否出现过独自进入黑暗区域的情况？'}
  ]
  if(metric==='cs') return [
    {id:'cs-wave',title:'减少无意义的漏刀',detail:role==='JUNGLE'?'规划连续刷野路线，避免无收益地在边路长时间等待。':'回城前处理好兵线，避免因无计划回城损失整波兵。',review:'10 分钟前是否有可以避免的漏刀或空转？'},
    {id:'cs-reset',title:'让回城时机配合资源',detail:'尽量在处理完当前兵线或野区营地后回城，减少返回路线的损失。',review:'回城是否导致错过一波兵线或一组野怪？'},
    {id:'cs-review',title:'检查 10 分钟补刀差',detail:'记录差距最大的时间段，区分对线压制、支援游走和主动放弃资源。',review:'差距主要来自哪一次决策？'}
  ]
  if(metric==='gold') return [
    {id:'gold-route',title:'提前规划下一段资源路线',detail:role==='JUNGLE'?'每次抓人前确认下一组营地或中立资源，抓不到就及时回到刷野节奏。':'观察下一波兵线位置，避免无收益游走导致经济损失。',review:'是否因为无收益移动损失了兵线或野怪？'},
    {id:'gold-reset',title:'减少低收益回城和等待',detail:'回城前先确认兵线、营地或地图目标，避免状态尚可却长时间空转。',review:'是否存在可以避免的等待或重复赶路？'},
    {id:'gold-review',title:'定位经济差形成的时间点',detail:'结合 10 分钟经济差和对局事件，找出主要损失来自阵亡、漏资源还是无效移动。',review:'本局最大的经济损失来自哪一类行为？'}
  ]
  return [
    {id:'kp-plan',title:'提前判断下一波团战',detail:'围绕即将刷新的资源观察队友位置，提前决定是否需要靠近。',review:'是否在队友需要时及时靠近？'},
    {id:'kp-position',title:'选择能持续输出或提供控制的位置',detail:'不要为了追击脱离队友，优先保证自己能参与关键交战。',review:'是否因过度追击而错过后续团战？'},
    {id:'kp-review',title:'复盘关键团战参与时机',detail:'检查自己是提前到场、迟到，还是在没有收益时被迫接团。',review:'参团率偏低主要是时机、位置还是决策问题？'}
  ]
}
export function actionFor(m:Metric,role:string){
  if(m==='kp') return '回城前先看下一处资源的时间，提前和队友确认集合位置，避免无意义地赶团。'
  if(m==='ready') return '资源刷新前一分钟先补给，和队友一起进河道，避免独自探草。'
  if(m==='cs') return role==='JUNGLE'?'支援前确认下一组野怪的刷新时间，抓不到人就及时回到刷野路线。':'回城前处理兵线，回看前十分钟漏掉最多小兵的那一波。'
  if(m==='gold') return role==='JUNGLE'?'抓人前先选好下一组野怪，没找到机会就回到刷野路线。':'回城前先看下一波兵线的位置，减少回线时漏掉的兵。'
  return role==='JUNGLE'?'进河道前先看邻近两路线权，队友不能先到就留好退路。':'过河道前确认敌方打野最后出现的位置，没视野时保留位移。'
}

export type Plan = {
  queue?:number; before?:number[]; checkedActions?:string[];
  champion:string; role:string; metric:Metric; baseline:number; start:number
  results:{id:string;started:number;value:number}[]
  recommendation?:{id:string;topic:string;text:string;feedback?:{attempts:number;executed:number;capturedAt:number}}
}
type Group = {champion:string;role:string;games:Sample[]}

export type RecommendationCandidate = {
  id:string; source?:string; done:boolean; ally:string; role?:string; metric?:Metric; topic:string; text:string
}
export function recommendationFor(goals:RecommendationCandidate[],plan:Plan) {
  const goal=goals.find(g=>g.source==='review' && !g.done &&
    g.ally===plan.champion && g.role===plan.role && g.metric===plan.metric)
  return goal?{id:goal.id,topic:goal.topic,text:goal.text}:undefined
}

export function recommendationFeedbackSnapshot(
  goal:{id:string;attempts:{success:boolean}[]}|undefined,
  recommendationId:string|undefined,
  capturedAt:number
) {
  if(!goal || !recommendationId || goal.id!==recommendationId) return undefined
  return {attempts:goal.attempts.length,executed:goal.attempts.filter(a=>a.success).length,capturedAt}
}

export const validStart=(started:number,now:number)=>Number.isFinite(started) && started>0 && started<=now

export function groups(rows:Sample[], champion='',now=Date.now()):Group[] {
  const byRole = new Map<string,Group>()
  const seen = new Set<string>()
  for (const row of [...rows].sort((a,b)=>b.started-a.started)) {
    if ((champion && row.champion!==champion) || !Object.hasOwn(positions,row.role) ||
        !validStart(row.started,now) || seen.has(row.id) || (row.gap==null && !row.hasTen)) continue
    seen.add(row.id)
    const key=row.champion+'/'+row.role
    const group=byRole.get(key) ?? {champion:row.champion,role:row.role,games:[]}
    group.games.push(row)
    byRole.set(key,group)
  }
  return [...byRole.values()].sort((a,b)=>b.games.length-a.games.length)
}

export function baselineFor(group:Group,metric:Metric) {
  const {champion,role}=group
  if(role==='UTILITY' && (metric==='cs'||metric==='gold')) return null
  const recent=group.games.slice(0,3).map(g=>valueOfGame(g,metric))
  if(recent.length<3 || recent.some(n=>n==null)) return null
  return {champion,role,metric,baseline:average(metric,recent as number[])}
}
export function historyForQueue(history:Plan[],queue:number) {
  return history.filter(p=>!queue || p.queue===queue)
}

export function formatDelta(metric:Metric,value:number) {
  const n=Number(value.toFixed(1))
  const unit=counted(metric)?' 场':metric==='kp'?' 个百分点':metric==='cs'?' 刀':' 金'
  return (n>0?'+':'')+n+unit
}

function priorities(group:Group){
  const safe=baselineFor(group,'safe')
  if(!safe) return []
  if(safe.baseline<2) return [safe]
  const ready=baselineFor(group,'ready')
  if(ready && ready.baseline<2) return [ready]
  const cs=baselineFor(group,'cs')
  const gold=baselineFor(group,'gold')
  const kp=baselineFor(group,'kp')
  const candidates=[]
  if(cs && cs.baseline<=-8) candidates.push(cs)
  if(gold && gold.baseline<0) candidates.push(gold)
  if(kp && kp.baseline<40) candidates.push(kp)
  return candidates.length?candidates:[safe]
}

export function recommend(group:Group){
  return priorities(group)[0] ?? null
}


const dayMs=86_400_000
const halfLifeDays=30
const maxAgeDays=90

// A reused game is not independent evidence, even in a different archived round.
function recentRounds(group:Group,history:Plan[],now:number) {
  const seen=new Set<string>()
  const starts=new Set<number>()
  return history.filter(p=>validPlan(p) && p.champion===group.champion && p.role===group.role &&
      p.results.length===3 && p.start>0 && p.results.every(r=>r.id.trim() && r.started<=now))
    .map(plan=>{
      const finished=Math.max(...plan.results.map(r=>r.started))
      const days=(now-finished)/dayMs
      const delta=average(plan.metric,plan.results.map(r=>r.value))-plan.baseline
      return {plan,finished,days,delta,weight:2**(-days/halfLifeDays)}
    })
    .filter(r=>r.days<=maxAgeDays)
    .sort((a,b)=>b.finished-a.finished || b.plan.start-a.plan.start)
    .filter(({plan})=>{
      if(starts.has(plan.start) || plan.results.some(r=>seen.has(r.id)))return false
      starts.add(plan.start)
      for(const r of plan.results)seen.add(r.id)
      return true
    })
}

function memoryFor(metric:Metric,rounds:ReturnType<typeof recentRounds>){
  const recent=rounds.filter(r=>r.plan.metric===metric).slice(0,3)
  const losses=recent.filter(r=>r.delta<0)
  const mass=recent.reduce((s,r)=>s+r.weight,0)
  const decline=losses.reduce((s,r)=>s+r.weight,0)
  // Do not compare gold, CS and participation in their native units.
  const eligible=recent.length===3 && mass>=1.5 && losses.length>=2 && decline>mass/2
  return {metric,rounds:recent.length,declined:losses.length,mass,eligible,
    score:eligible?decline:0}
}

export type FocusDecision = {
  plan:ReturnType<typeof recommend>
  previous?:{metric:Metric;delta:number}
  decision:'initial'|'continue'|'switch'
  reason:string
  memory:ReturnType<typeof memoryFor>[]
  baselineMetric?:Metric
  followUp?:string
}

export function trainingFocus(group:Group,history:Plan[],now=Date.now()):FocusDecision {
  const candidates=priorities(group)
  const baseline=candidates[0] ?? null
  const rounds=recentRounds(group,history,now)
  const latest=rounds[0]
  const memory=candidates.length>1?candidates.map(c=>memoryFor(c.metric,rounds)):[]
  const best=memory.filter(m=>m.eligible).sort((a,b)=>b.score-a.score)[0]
  const plan=candidates.find(c=>c.metric===best?.metric) ?? baseline
  if(!latest || !plan) return {
    plan,memory,decision:'initial',baselineMetric:baseline?.metric,
    reason:plan?'根据最近三场有效对局和既定阈值确定当前训练重点。':'当前数据没有达到生成训练目标所需的条件。'
  }
  const previous={metric:latest.plan.metric,delta:latest.delta}
  const same=previous.metric===plan.metric
  const outcome=previous.delta>0?'有所改善':previous.delta<0?'有所下降':'暂时持平'
  const reason=best
    ? metricNames[plan.metric]+'在最近三轮训练中至少两轮下降，近期下降的权重较高，建议优先练习。'
    : same?'上一轮'+metricNames[plan.metric]+outcome+'，根据最近三场表现，建议继续巩固。'
    :'上一轮训练的是'+metricNames[previous.metric]+'，根据最近三场表现，训练重点调整为'+metricNames[plan.metric]+'。'

  // Self-reported checks can suggest a practice action, never alter the measured result.
  const last=rounds.find(r=>r.plan.metric===plan.metric)
  let followUp:string|undefined
  if(last && last.days<=halfLifeDays && last.delta<=0 && last.plan.checkedActions?.length){
    const action=trainingActionsFor(plan.metric,plan.role).find(a=>!last.plan.checkedActions?.includes(a.id))
    followUp=action?'上次练习这项指标时还有动作未勾选。这次可以先试试「'+action.title+'」。'
      :'上次已勾选全部动作，指标仍未提高。建议回看一场录像，核对动作时机。'
  }
  return {plan,memory,baselineMetric:baseline?.metric,previous,decision:same?'continue':'switch',reason,followUp}
}

export function exclusion(plan:Plan, game:Sample,now=Date.now()) {
  if (plan.results.some(r=>r.id===game.id)) return '已计入本轮'
  if (plan.results.length>=3) return '本轮已满'
  if (!validStart(game.started,now)) return '开局时间无效'
  if (game.started<=plan.start) return '计划开始前的对局'
  if (game.champion!==plan.champion) return '英雄不同'
  if (game.role!==plan.role) return '位置不同'
  if (plan.queue && game.queue!==plan.queue) return '队列不同'
  if (valueOfGame(game,plan.metric)==null) return '缺少目标指标'
  return ''
}

export function startPlan(group:Group, metric:Metric,queue:number,now:number):Plan|null{
  const baseline=baselineFor(group,metric)
  if(!baseline) return null
  const samples=group.games.slice(0,3)
  if(samples.some(g=>!validStart(g.started,now) || (queue && queue!==g.queue))) return null
  return {...baseline,queue,start:now,results:[],before:samples.map(g=>valueOfGame(g,metric)!).reverse()}
}

export function track(plan:Plan, game:Sample):Plan {
  if(exclusion(plan,game)) return plan
  const value=valueOfGame(game,plan.metric)
  if(value==null) return plan
  return {...plan,results:[...plan.results,{id:game.id,started:game.started,value}].sort((a,b)=>a.started-b.started)}
}

export function validPlan(p:any):p is Plan {
  if(!p || typeof p.champion!=='string' || !Object.hasOwn(positions,p.role) ||
     !Object.hasOwn(metricNames,p.metric) || ![undefined,0,420,440].includes(p.queue) ||
     !Number.isFinite(p.start) || !Array.isArray(p.results) || p.results.length>3) return false
  const valid=(n:number,base=false)=>Number.isInteger(n) && (counted(p.metric)?n>=0 && n<=(base?3:1):
    p.metric==='kp'?n>=0 && n<=100:Math.abs(n)<=(p.metric==='gold'?100000:2000))
  if(p.before!==undefined && (!Array.isArray(p.before) || p.before.length!==3 ||
    !p.before.every((n:number)=>valid(n)) || average(p.metric,p.before)!==p.baseline)) return false
  const recommendation=p.recommendation
  if(recommendation!==undefined && (!recommendation || typeof recommendation.id!=='string' ||
    typeof recommendation.topic!=='string' || typeof recommendation.text!=='string' ||
    !recommendation.id || !recommendation.text ||
    (recommendation.feedback!==undefined && (!recommendation.feedback ||
      !Number.isSafeInteger(recommendation.feedback.attempts) || recommendation.feedback.attempts<0 ||
      recommendation.feedback.attempts>50 || !Number.isSafeInteger(recommendation.feedback.executed) ||
      recommendation.feedback.executed<0 || recommendation.feedback.executed>recommendation.feedback.attempts ||
      !Number.isFinite(recommendation.feedback.capturedAt) || recommendation.feedback.capturedAt<=0)))) return false
  if(p.checkedActions!==undefined && (!Array.isArray(p.checkedActions) || new Set(p.checkedActions).size!==p.checkedActions.length || p.checkedActions.some((id:string)=>!trainingActionsFor(p.metric,p.role).some(action=>action.id===id)))) return false
  return valid(p.baseline,true) && p.results.every((r:any)=>r && typeof r.id==='string' &&
    valid(r.value) && r.started>p.start && Number.isFinite(r.started)) &&
    new Set(p.results.map((r:any)=>r.id)).size===p.results.length
}

export function eligibleSample(row:Sample|undefined, saved:Sample[], now:number):row is Sample {
  return !!row && !!row.hasTen && Object.hasOwn(positions,row.role) && validStart(row.started,now) &&
    !saved.some(g=>g.id===row.id) &&
    (saved.length<50 || row.started>Math.min(...saved.map(g=>g.started)))
}

export type TrainingTrend = {
  metric:Metric; rounds:number; improved:number; unchanged:number; declined:number;
  before:number; after:number; delta:number; lastDelta:number
}


export type TrainingProfileItem = {
  metric:Metric; rounds:number; improved:number; unchanged:number; declined:number;
  averageDelta:number; recentDelta:number; status:'accumulating'|'needs_attention'|'improving'|'stable'|'fluctuating'
}

/**
 * Longitudinal signals from completed rounds only. Three rounds are required
 * before assigning a direction; recent deltas are compared only within a metric.
 */
export function trainingProfileFor(history:Plan[],champion:string,role:string):TrainingProfileItem[] {
  const completed=history.filter(plan=>plan.champion===champion && plan.role===role && plan.results.length===3)
  const byMetric=new Map<Metric,{delta:number;start:number}[]>()
  for(const plan of completed){
    const rows=byMetric.get(plan.metric)??[]
    rows.push({delta:average(plan.metric,plan.results.map(result=>result.value))-plan.baseline,start:plan.start})
    byMetric.set(plan.metric,rows)
  }
  const statusRank={needs_attention:0,fluctuating:1,accumulating:2,improving:3,stable:4}
  return [...byMetric].map(([metric,rows])=>{
    rows.sort((a,b)=>b.start-a.start)
    const recent=rows.slice(0,3)
    const declined=rows.filter(row=>row.delta<0).length
    const improved=rows.filter(row=>row.delta>0).length
    let status:TrainingProfileItem['status']='accumulating'
    if(rows.length>=3){
      const down=recent.filter(row=>row.delta<0).length
      const up=recent.filter(row=>row.delta>0).length
      status=down>=2?'needs_attention':up>=2?'improving':recent.every(row=>row.delta>=0)?'stable':'fluctuating'
    }
    return {
      metric,rounds:rows.length,improved,unchanged:rows.length-improved-declined,declined,
      averageDelta:rows.reduce((sum,row)=>sum+row.delta,0)/rows.length,
      recentDelta:recent.reduce((sum,row)=>sum+row.delta,0)/recent.length,status
    }
  }).sort((a,b)=>statusRank[a.status]-statusRank[b.status] || b.rounds-a.rounds)
}

/** Compare completed three-game plans for the same champion, role and metric. */
export function completedTrend(history:Plan[],champion:string,role:string):TrainingTrend[] {
  const byMetric=new Map<Metric,{before:number;after:number;delta:number;start:number}[]>()
  for (const plan of history.filter(p=>p.champion===champion && p.role===role && p.results.length===3)) {
    const after=average(plan.metric,plan.results.map(r=>r.value))
    const rows=byMetric.get(plan.metric) ?? []
    rows.push({before:plan.baseline,after,delta:after-plan.baseline,start:plan.start})
    byMetric.set(plan.metric,rows)
  }
  return [...byMetric].map(([metric,rows])=>{
    rows.sort((a,b)=>b.start-a.start)
    return {
      metric,rounds:rows.length,
      improved:rows.filter(r=>r.delta>0).length,
      unchanged:rows.filter(r=>r.delta===0).length,
      declined:rows.filter(r=>r.delta<0).length,
      before:rows.reduce((n,r)=>n+r.before,0)/rows.length,
      after:rows.reduce((n,r)=>n+r.after,0)/rows.length,
      delta:rows.reduce((n,r)=>n+r.delta,0)/rows.length,
      lastDelta:rows[0].delta
    }
  }).sort((a,b)=>b.rounds-a.rounds)
}


export type RecommendationOutcome = {
  topic:string; metric:Metric; rounds:number; improved:number; unchanged:number; declined:number;
  averageDelta:number; recommendations:number; feedbackRecommendations:number;
  attempts:number; executed:number; executionRate:number|null
}

/** Descriptive outcomes for recommendation-linked rounds, scoped to one champion and role. */
export function recommendationOutcomesFor(history:Plan[],champion:string,role:string):RecommendationOutcome[] {
  type Accumulator={topic:string;metric:Metric;deltas:number[];latestFeedback:Map<string,{attempts:number;executed:number;capturedAt:number}>;recommendationIds:Set<string>}
  const grouped=new Map<string,Accumulator>()
  for(const plan of history){
    const recommendation=plan.recommendation
    if(plan.champion!==champion || plan.role!==role || plan.results.length!==3 || !recommendation) continue
    const key=recommendation.topic+'/'+plan.metric
    const row:Accumulator=grouped.get(key)??{topic:recommendation.topic,metric:plan.metric,deltas:[],latestFeedback:new Map(),recommendationIds:new Set()}
    row.recommendationIds.add(recommendation.id)
    const after=average(plan.metric,plan.results.map(result=>result.value))
    row.deltas.push(after-plan.baseline)
    const feedback=recommendation.feedback
    if(feedback){
      const previous=row.latestFeedback.get(recommendation.id)
      if(!previous || feedback.capturedAt>previous.capturedAt)
        row.latestFeedback.set(recommendation.id,feedback)
    }
    grouped.set(key,row)
  }
  return [...grouped.values()].map(row=>{
    const feedback=[...row.latestFeedback.values()]
    const attempts=feedback.reduce((sum,item)=>sum+item.attempts,0)
    const executed=feedback.reduce((sum,item)=>sum+item.executed,0)
    return {
      topic:row.topic,metric:row.metric,rounds:row.deltas.length,
      improved:row.deltas.filter(delta=>delta>0).length,
      unchanged:row.deltas.filter(delta=>delta===0).length,
      declined:row.deltas.filter(delta=>delta<0).length,
      averageDelta:row.deltas.reduce((sum,delta)=>sum+delta,0)/row.deltas.length,
      recommendations:row.recommendationIds.size,
      feedbackRecommendations:feedback.filter(item=>item.attempts>0).length,
      attempts,executed,executionRate:attempts?Math.round(100*executed/attempts):null
    }
  }).sort((a,b)=>b.rounds-a.rounds || a.topic.localeCompare(b.topic,'zh-CN'))
}

const week=7*24*60*60*1000
function period(games:Sample[]) {
  const safe=games.filter(g=>!g.early).length
  const gaps=games.flatMap(g=>g.gap==null?[]:[g.gap])
  return {games,safe,rate:games.length?Math.round(100*safe/games.length):null,
    compared:gaps.length,gold:gaps.length?Math.round(gaps.reduce((a,b)=>a+b,0)/gaps.length):null}
}

export function weekly(rows:Sample[],champion:string,now:number) {
  const start=now-week
  return groups(rows.filter(g=>g.started<=now && g.started>now-2*week),champion,now)
    .flatMap(({champion,role,games})=>{
      const recent=period(games.filter(g=>g.started>start))
      if (!recent.games.length) return []
      const prior=period(games.filter(g=>g.started<=start))
      const safeDelta=recent.games.length>=3 && prior.games.length>=3 ? recent.rate!-prior.rate! : null
      const goldDelta=recent.compared>=3 && prior.compared>=3 ? recent.gold!-prior.gold! : null
      const focus=recommend({champion,role,games:recent.games})
      return [{champion,role,recent,prior,safeDelta,goldDelta,focus}]
    }).sort((a,b)=>b.recent.games.length-a.recent.games.length)
}

export function performance(games:Sample[]) {
  const recent=games.slice(0,3)
  const dimensions=(Object.keys(metricNames) as Metric[]).map(metric=>{
    const values=recent.flatMap(g=>valueOfGame(g,metric)??[])
    const prior=games.slice(3,6).flatMap(g=>valueOfGame(g,metric)??[])
    const display=(xs:number[])=>!xs.length?'暂无数据':counted(metric)?
      average(metric,xs)+'/'+xs.length+' 场':formatMetric(metric,average(metric,xs))
    return {metric,count:values.length,value:display(values),
      prior:prior.length===3 && values.length===3?display(prior):null}
  })
  const known=recent.filter(r=>r.objectives!=null && r.objectives>0 && r.secured!=null &&
    r.secured>=0 && r.secured<=r.objectives)
  const total=known.reduce((n,r)=>n+r.objectives!,0)
  const won=known.reduce((n,r)=>n+r.secured!,0)
  return {dimensions,total,won,known:known.length}
}
