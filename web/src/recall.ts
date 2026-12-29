import {groups,positions,validStart} from './plan.ts'
import type {Sample} from './timeline.ts'

export const choices={auto:'根据近期表现',safe:'前期生存',ready:'资源准备',kp:'参团时机',off:'关闭历史召回'}
export type Preference=keyof typeof choices
export function preference(value:string|null):Preference {
  if(value===null)return 'auto'
  return Object.hasOwn(choices,value)?value as Preference:'off'
}

type Context=Pick<Sample,'id'|'started'|'champion'|'role'|'queue'>
const day=86_400_000
export function priorGames(rows:Sample[],game:Context,excluded=new Set([game.id]),now=Date.now()) {
  if(!game.queue || !Number.isInteger(game.queue) || game.queue<1 || !validStart(game.started,now) ||
     !Object.hasOwn(positions,game.role))return []
  const eligible=rows.filter(r=>r.id.trim() && !excluded.has(r.id) && r.queue===game.queue &&
    r.role===game.role && r.champion===game.champion && r.started<game.started &&
    game.started-r.started<=90*day && r.hasTen!==false)
  return groups(eligible,game.champion,game.started)[0]?.games.slice(0,10)??[]
}

// A sample counts half as much after 30 days. Keep raw rates unweighted for inspection.
export function strength(past:Sample[],at:number) {
  const weight=past.reduce((sum,g)=>sum+2**(-(at-g.started)/(30*day)),0)
  return past.length<3 || weight<1.5?'不足':past.length>=6 && weight>=4?'较充分':'初步'
}
