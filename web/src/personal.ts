import type { Sample } from './timeline'
import type { Goal } from './training'

export function personal(group:{champion:string;role:string;games:Sample[]},
  members:{id:string;rank:number}[]|null, goals:Goal[]|null) {
  const {champion,role}=group
  // groups() supplies deduplicated, newest-first games with a ten-minute sample.
  const recent=group.games.slice(0,10)
  const gaps=recent.flatMap(g=>g.gap==null?[]:[g.gap])
  const attempts=goals?.filter(g=>g.ally===champion)
    .flatMap(g=>g.attempts.map(a=>({topic:g.topic,at:a.at,success:a.success})))
    .sort((a,b)=>b.at-a.at)
  const topic=attempts?.[0]?.topic
  const practice=attempts?.filter(a=>a.topic===topic).slice(0,5) ?? []
  return {
    champion,role,games:recent.length,early:recent.filter(g=>g.early).length,
    compared:gaps.length,gap:gaps.length?Math.round(gaps.reduce((a,b)=>a+b,0)/gaps.length):null,
    rank:members?.find(m=>m.id===champion)?.rank ?? null,
    topic:topic ?? null,attempts:practice.length,hits:practice.filter(a=>a.success).length
  }
}
export type Personal=ReturnType<typeof personal>
