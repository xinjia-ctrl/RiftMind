import {isRift,type Game} from './focus.ts'
import type {MatchSummary} from './home'
import type {Plan} from './plan'
import type {Sample} from './timeline'

// Only reattach a restored summary when the new history has one exact match.
// Keep the existing account-scoped summary free of match IDs and rosters.
export function resolveMatch(summary:MatchSummary,games:Game[]){
  if(!Number.isSafeInteger(summary.started) || summary.started<=0)return
  const matches=games.filter(g=>isRift(g) && g.started===summary.started && g.queue===summary.queue &&
    g.champion===summary.champion && g.role===summary.role && g.win===summary.win &&
    g.kills===summary.kills && g.deaths===summary.deaths && g.assists===summary.assists)
  return matches.length===1?matches[0]:undefined
}

export function resultFor(plan:Plan,game:Game){
  if(!isRift(game) || plan.champion!==game.champion || plan.role!==game.role ||
    (plan.queue && plan.queue!==game.queue))return
  return plan.results.find(r=>r.id===game.id && r.started===game.started)
}

export function matchState(game:Game,rows:Sample[],plan?:Plan){
  if(!isRift(game))return '仅结算'
  const result=plan && resultFor(plan,game)
  if(result)return result.executed===undefined?'本轮待自评':result.executed?'本轮已执行':'本轮未执行'
  const row=rows.find(r=>r.id===game.id)
  return row?.reminder?'已留提醒':row?'已入画像':'可复盘'
}

export function roundState(plan:Plan,games:Game[]){
  const rows=plan.results.map((r,i)=>({
    number:i+1,game:games.find(g=>resultFor(plan,g)===r),rated:r.executed!==undefined
  }))
  const pending=rows.filter(r=>!r.rated)
  return {rows,pending:pending.length,next:pending.find(r=>r.game)?.game,
    label:pending.length?pending.length+' 场待自评':rows.length===3?'可归档':'还需 '+(3-rows.length)+' 场'}
}
