export type Attempt = { at: number; success: boolean }
const limit = 50

export function readAttempts(value: unknown): Attempt[] {
  if (!Array.isArray(value)) return []
  return value.filter(a => a && Number.isSafeInteger(a.at) && a.at > 0 &&
    a.at <= 8.64e15 && typeof a.success === 'boolean').slice(0, limit)
}

export function recordAttempt(previous: Attempt[], success: boolean, at = Date.now()) {
  return [{ at, success }, ...previous].slice(0, limit)
}

export function progress(attempts: Attempt[]) {
  const recent = attempts.slice(0, 5)
  return { count: recent.length, hits: recent.filter(a => a.success).length }
}


export type FeedbackGoal = {
  source?:'review'|'manual'
  topic:string
  done:boolean
  attempts:Attempt[]
}
export type FeedbackSummary = {
  recommendations:number
  withFeedback:number
  feedbackCoverage:number|null
  attempts:number
  executed:number
  executionRate:number|null
  completed:number
  topics:{topic:string;recommendations:number;withFeedback:number;attempts:number;executed:number;executionRate:number|null}[]
}

/**
 * Summarize only explicitly tagged review-generated recommendations.
 * Coverage means a recommendation has at least one self-reported follow-up;
 * execution rate means reported executions / all recorded attempts.
 */
export function feedbackSummary(goals:FeedbackGoal[]):FeedbackSummary {
  const rows=goals.filter(g=>g.source==='review')
  const topics=new Map<string,{recommendations:number;withFeedback:number;attempts:number;executed:number}>()
  let withFeedback=0,attempts=0,executed=0,completed=0
  for(const goal of rows){
    const count=goal.attempts.length
    const hits=goal.attempts.filter(a=>a.success).length
    if(count)withFeedback++
    attempts+=count
    executed+=hits
    if(goal.done)completed++
    const row=topics.get(goal.topic)??{recommendations:0,withFeedback:0,attempts:0,executed:0}
    row.recommendations++
    if(count)row.withFeedback++
    row.attempts+=count
    row.executed+=hits
    topics.set(goal.topic,row)
  }
  return {
    recommendations:rows.length,withFeedback,
    feedbackCoverage:rows.length?Math.round(100*withFeedback/rows.length):null,
    attempts,executed,executionRate:attempts?Math.round(100*executed/attempts):null,
    completed,
    topics:[...topics].map(([topic,row])=>({...row,topic,
      executionRate:row.attempts?Math.round(100*row.executed/row.attempts):null
    })).sort((a,b)=>b.recommendations-a.recommendations)
  }
}
