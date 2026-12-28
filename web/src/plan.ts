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
export function actionFor(m:Metric,role:string){
  if(m==='kp') return '回城前先看下一处资源的时间，提前和队友确认集合位置，避免无意义地赶团。'
  if(m==='ready') return '资源刷新前一分钟先补给，和队友一起进河道，避免独自探草。'
  if(m==='cs') return role==='JUNGLE'?'支援前确认下一组野怪的刷新时间，抓不到人就及时回到刷野路线。':'回城前处理兵线，回看前十分钟漏掉最多小兵的那一波。'
  if(m==='gold') return role==='JUNGLE'?'抓人前先选好下一组野怪，没找到机会就回到刷野路线。':'回城前先看下一波兵线的位置，减少回线时漏掉的兵。'
  return role==='JUNGLE'?'进河道前先看邻近两路线权，队友不能先到就留好退路。':'过河道前确认敌方打野最后出现的位置，没视野时保留位移。'
}

export type Plan = {
  queue?:number; before?:number[];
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
export function recommend(group:Group){
  const safe=baselineFor(group,'safe')
  if(!safe || safe.baseline<2) return safe
  const ready=baselineFor(group,'ready')
  if(ready && ready.baseline<2) return ready
  const cs=baselineFor(group,'cs')
  if(cs && cs.baseline<=-8) return cs
  const gold=baselineFor(group,'gold')
  if(gold && gold.baseline<0) return gold
  const kp=baselineFor(group,'kp')
  if(kp && kp.baseline<40) return kp
  return safe
}


export type FocusDecision = {
  plan:ReturnType<typeof recommend>
  previous?:{metric:Metric;delta:number}
  decision:'initial'|'continue'|'switch'
  reason:string
}

/** Explain how the current data-driven focus relates to the latest completed training round. */
export function trainingFocus(group:Group,history:Plan[]):FocusDecision {
  const plan=recommend(group)
  const latest=history
    .filter(item=>item.champion===group.champion && item.role===group.role && item.results.length===3)
    .sort((a,b)=>b.start-a.start)[0]
  if(!latest || !plan) return {
    plan,decision:'initial',
    reason:plan?'根据最近三场有效对局和既定阈值确定当前训练重点。':'当前数据没有达到生成训练目标所需的条件。'
  }
  const delta=average(latest.metric,latest.results.map(result=>result.value))-latest.baseline
  if(latest.metric!==plan.metric) return {
    plan,previous:{metric:latest.metric,delta},decision:'switch',
    reason:'上一轮训练的是'+metricNames[latest.metric]+'；当前三场数据中它已不再优先触发训练阈值，训练重点调整为'+metricNames[plan.metric]+'。'
  }
  const outcome=delta>0?'有所改善':delta<0?'有所下降':'暂时持平'
  return {
    plan,previous:{metric:latest.metric,delta},decision:'continue',
    reason:'上一轮'+metricNames[latest.metric]+outcome+'，但当前三场数据仍触发该项训练阈值，建议继续巩固。'
  }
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
