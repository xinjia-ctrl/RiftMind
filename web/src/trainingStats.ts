import type {Plan} from './plan.ts'
import {average,type Metric} from './trainingMetrics.ts'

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
