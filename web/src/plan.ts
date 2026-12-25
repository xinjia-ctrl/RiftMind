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

export function eligibleSample(row:Sample|undefined, saved:Sample[], now:number):row is Sample {
  return !!row && !!row.hasTen && Object.hasOwn(positions,row.role) && row.started>0 &&
    row.started<=now && !saved.some(g=>g.id===row.id) &&
    (saved.length<50 || row.started>Math.min(...saved.map(g=>g.started)))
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
  return groups(rows.filter(g=>g.started<=now && g.started>now-2*week),champion)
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
