import type { Sample } from './timeline'

export const positions:Record<string,string> = {
  TOP:'上路',JUNGLE:'打野',MIDDLE:'中路',BOTTOM:'下路',UTILITY:'辅助'
}
export type Metric = 'safe' | 'gold'
export type Plan = {
  champion:string; role:string; metric:Metric; baseline:number; start:number
  results:{id:string;started:number;value:number}[]
}
type Group = {champion:string;role:string;games:Sample[]}

export function groups(rows:Sample[], champion=''):Group[] {
  const byRole = new Map<string,Group>()
  const seen = new Set<string>()
  for (const row of [...rows].sort((a,b)=>b.started-a.started)) {
    if ((champion && row.champion!==champion) || !Object.hasOwn(positions,row.role) ||
        row.started<=0 || seen.has(row.id) || (row.gap==null && !row.hasTen)) continue
    seen.add(row.id)
    const key=row.champion+'/'+row.role
    const group=byRole.get(key) ?? {champion:row.champion,role:row.role,games:[]}
    group.games.push(row)
    byRole.set(key,group)
  }
  return [...byRole.values()].sort((a,b)=>b.games.length-a.games.length)
}

export function recommend(group:Group):Omit<Plan,'start'|'results'>|null {
  const {champion,role}=group
  const recent=group.games.slice(0,3)
  if (recent.length<3) return null
  const safe=recent.filter(g=>!g.early).length
  if (safe>=2 && role!=='UTILITY' && recent.every(g=>g.gap!=null)) {
    const average=Math.round(recent.reduce((sum,g)=>sum+g.gap!,0)/3)
    if (average<0) return {champion,role,metric:'gold',baseline:average}
  }
  return {champion,role,metric:'safe',baseline:safe}
}

export function track(plan:Plan, game:Sample):Plan {
  if (plan.results.length>=3 || game.champion!==plan.champion || game.role!==plan.role ||
      game.started<=plan.start || plan.results.some(r=>r.id===game.id) ||
      (game.gap==null && (plan.metric==='gold' || !game.hasTen))) return plan
  const value=plan.metric==='gold' ? game.gap! : Number(!game.early)
  return {...plan,results:[...plan.results,{id:game.id,started:game.started,value}].sort((a,b)=>a.started-b.started)}
}

export function validPlan(p:any):p is Plan {
  return !!p && typeof p.champion==='string' && Object.hasOwn(positions,p.role) &&
    ['safe','gold'].includes(p.metric) && Number.isFinite(p.baseline) && Number.isFinite(p.start) &&
    Array.isArray(p.results) && p.results.length<=3 && p.results.every((r:any)=>
      r && typeof r.id==='string' && Number.isFinite(r.value) && r.started>p.start && Number.isFinite(r.started))
}
