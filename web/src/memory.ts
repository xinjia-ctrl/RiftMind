import {participation,type Sample,type Roster} from './timeline.ts'
import {priorGames,strength,type Preference} from "./recall.ts"
import {positions,recommend,actionFor,average,validPlan,type Plan} from './plan.ts'

type Game=Pick<Sample,'id'|'started'|'champion'|'role'> & {mapId:number;queue?:number;player?:number;roster?:Roster}
export type Observation={csDiff?:number|null;objectives?:number;secured?:number;exposed?:boolean;early:boolean;gap:number|null;multi:number}
export type Memory={champion:string;role:string;games:number;early:number;compared:number;gap:number|null;
  windows?:{recentEarly:number;priorEarly:number;recentGold:number|null;priorGold:number|null;multi:number}}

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
    if(matched.some(g=>g.queue!==matched[0].queue))return []
    const past=priorGames(games,{...matched[0],started:start},ids)
    if(strength(past,start)==='不足') return []
    const summary:Memory={champion,role,...stats(past)}
    const {recent,prior}=trend(past)
    if(prior) summary.windows={
      recentEarly:recent.early,priorEarly:prior.early,
      recentGold:recent.compared===3?recent.gap:null,priorGold:prior.compared===3?prior.gap:null,
      multi:past.filter(g=>g.multi>0).length
    }
    return [summary]
  })
}

export function samplesForReport(rows:{number:number;sample?:Observation|null}[],current:Game[],saved:Sample[]):Sample[] {
  const seen=new Set(saved.map(g=>g.id))
  return rows.flatMap(({number,sample})=>{
    const game=current[number-1]
    if(!sample || !game || game.mapId!==11 || seen.has(game.id)) return []
    seen.add(game.id)
    const {id,started,champion,role}=game
    return [{id,started,champion,role,hasTen:true,early:sample.early,gap:sample.gap,multi:sample.multi,
      queue:game.queue,kp:participation(game),csDiff:sample.csDiff,objectives:sample.objectives,secured:sample.secured,exposed:sample.exposed}]
  }).sort((a,b)=>a.started-b.started)
}

export function trainingSummary(plan:Plan|undefined,current:Game[]) {
  if(!plan || !validPlan(plan) || !current.some(g=>g.mapId===11 && g.champion===plan.champion &&
    g.role===plan.role && (!plan.queue || plan.queue===g.queue))) return
  const {champion,role,metric,baseline,results}=plan
  const count=results.length
  return {champion,role,metric,baseline,count,after:count===3?average(metric,results.map(r=>r.value)):null}

}

export type Lesson={number:number;kind:string;hero:string;exercise:string}
export function rememberLesson(previous:Lesson[],exercise:string,card?:{number:number;hero:string;source:string}) {
  if(!card) return previous
  const category=card.source.split('/')[1]
  const kind=category==='vs'?'对线':category
  if(!['打法','连招','团战','出装','对线'].includes(kind)) return previous
  return [{number:card.number,hero:card.hero,kind,exercise},
    ...previous.filter(l=>l.number!==card.number || l.kind!==kind)].slice(0,3)
}

export function practiceMemory(past:Sample[],game:Game,choice:Preference) {
  if(choice==='off' || !Object.hasOwn(positions,game.role))return
  const confidence=strength(past,game.started)
  const {recent,prior,delta}=trend(past)
  const group={champion:game.champion,role:game.role,games:past}
  const metric=choice==='auto' ? confidence==='不足'?undefined:recommend(group)?.metric : choice
  if(!metric && !past.length)return
  return {confidence,recent,prior,delta,metric,action:metric?actionFor(metric,game.role):undefined}
}
