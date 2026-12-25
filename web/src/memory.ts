import type {Sample} from './timeline'

type Game=Pick<Sample,'id'|'started'|'champion'|'role'> & {mapId:number}
export type Observation={early:boolean;gap:number|null;multi:number}
export type Memory={champion:string;role:string;games:number;early:number;compared:number;gap:number|null}

function stats(games:Sample[]) {
  const gaps=games.flatMap(g=>g.gap==null?[]:[g.gap])
  return {games:games.length,early:games.filter(g=>g.early).length,compared:gaps.length,
    gap:gaps.length?Math.round(gaps.reduce((a,b)=>a+b,0)/gaps.length):null}
}

// Input groups are newest first and deduplicated by plan.groups.
export function trend(games:Sample[]) {
  const recent=stats(games.slice(0,3))
  const prior=games.length>=6?stats(games.slice(3,6)):null
  return {recent,prior,delta:prior?.compared===3 && recent.compared===3 ? recent.gap!-prior.gap! : null}
}

export function recall(groups:{champion:string;role:string;games:Sample[]}[],current:Game[]):Memory[] {
  const ids=new Set(current.map(g=>g.id))
  return groups.flatMap(({champion,role,games})=>{
    const matched=current.filter(g=>g.mapId===11 && g.champion===champion && g.role===role)
    if(!matched.length) return []
    const start=Math.min(...matched.map(g=>g.started))
    const past=games.filter(g=>!ids.has(g.id) && g.started<start).slice(0,10)
    return past.length?[{champion,role,...stats(past)}]:[]
  })
}

export function samplesForReport(rows:{number:number;sample?:Observation|null}[],current:Game[],saved:Sample[]):Sample[] {
  const seen=new Set(saved.map(g=>g.id))
  return rows.flatMap(({number,sample})=>{
    const game=current[number-1]
    if(!sample || !game || game.mapId!==11 || seen.has(game.id)) return []
    seen.add(game.id)
    const {id,started,champion,role}=game
    return [{id,started,champion,role,hasTen:true,early:sample.early,gap:sample.gap,multi:sample.multi}]
  }).sort((a,b)=>a.started-b.started)
}
