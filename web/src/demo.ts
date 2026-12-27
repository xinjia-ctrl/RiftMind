import type {Game} from './focus.ts'
import {sampleFor} from './focus.ts'
import type {Report,Sample,Moment} from './timeline.ts'
import {groups,recommend,startPlan,track,type Plan} from './plan.ts'

// Synthetic inputs have no Riot IDs or snapshot. Every transition stays in this object.
export const examples=[
  {name:'纳尔 · 首次复盘',champion:'Gnar',opponent:'Camille',deaths:[402,970,1527],kills:4,assists:8,
    gold:[0,0,5,35,40,55,70,-110,-195,-205,-280],cs:[0,0,0,1,2,3,4,-1,-4,-5,-8],
    older:[],more:[false,true],next:[false,true,false]},
  {name:'兰博 · 已有三场',champion:'Rumble',opponent:'Aatrox',deaths:[1016,1473],kills:6,assists:4,
    gold:[0,0,15,30,5,-70,-90,-140,-180,-215,-265],cs:[0,0,0,1,0,-3,-4,-7,-10,-12,-14],
    older:[-10,-12],more:[],next:[-4,-7,-1]},
  {name:'青钢影 · 时间线缺失',champion:'Camille',opponent:'Jax',deaths:[506,765,1101,1434],kills:3,assists:5,
    gold:[0,0,20,-10,30,65,30,10,-10,-225,-250],cs:[0,0,1,0,1,3,2,2,1,-2,-4],
    older:[true,false],more:[],next:[true,true,false],missing:true}
]

export function fixture(index:number){
  const e=examples[index]
  const game:Game={
    id:'demo-3',mapId:11,started:3,seconds:1694,win:false,player:1,rival:6,role:'TOP',queue:420,cs:172,
    champion:e.champion,opponent:e.opponent,kills:e.kills,deaths:e.deaths.length,assists:e.assists,
    roster:{1:{champion:e.champion,team:100},6:{champion:e.opponent,team:200},7:{champion:'LeeSin',team:200}}
  }
  const events:Moment[]=e.deaths.map((seconds,i)=>({
    seconds,killer:6,team:200,assists:index===0 && !i?[7]:[],kind:'DEATH',x:null,y:null
  }))
  const trend=e.gold.map((goldDiff,i)=>({seconds:i*60,gold:500+i*260+goldDiff,cs:i*7+e.cs[i],jungle:0,goldDiff,csDiff:e.cs[i]}))
  const report:Report={trend,points:[trend[5],trend[10]],events,deaths:e.deaths}
  return {game,report}
}
function extra(champion:string,started:number,v:boolean|number):Sample{
  return {id:'demo-'+started,started,champion,role:'TOP',queue:420,hasTen:true,
    early:v===true,gap:null,csDiff:typeof v==='number'?v:null,multi:0}
}
export function demo(index:number){
  const e=examples[index]
  const {game,report}=fixture(index)
  const rows=e.older.map((n,i)=>extra(e.champion,i+1,n))
  if(!e.missing) rows.push(sampleFor(game,report)!)
  return {index,game,report,rows,blocked:!!e.missing,saved:false,archived:false,plan:null as Plan|null}
}
export type Demo=ReturnType<typeof demo>
export function advance(s:Demo) {
  const e=examples[s.index]
  if(s.blocked) {
    s.blocked=false
    s.rows.push(sampleFor(s.game,s.report)!)
  } else if(s.plan){
    const n=s.plan.results.length
    if(n===3)s.archived=true
    else s.plan=track(s.plan,extra(e.champion,7+n,e.next[n]))
  } else if(s.rows.length===3){
    const group=groups(s.rows)[0]
    const target=recommend(group)
    if(target)s.plan=startPlan(group,target.metric,420,6)
  } else if(!s.saved) s.saved=true
  else s.rows.push(extra(e.champion,3+s.rows.length,e.more[s.rows.length-1]))
}
