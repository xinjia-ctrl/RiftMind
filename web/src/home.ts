export type MatchSummary = {
  champion:string; role:string; win:boolean; kills:number; deaths:number; assists:number
  started:number; queue:number
}
export type Overview = {account:string; queue:number; updated:number; games:MatchSummary[]}

export function overview(account:string,queue:number,games:MatchSummary[],updated:number):Overview {
  return {account:account.trim(),queue,updated,games:games.slice(0,5).map(
    ({champion,role,win,kills,deaths,assists,started,queue})=>({champion,role,win,kills,deaths,assists,started,queue})
  )}
}

export function restore(raw:string|null):Overview|undefined {
  if (!raw) return
  try {
    const data=JSON.parse(raw)
    if (typeof data.account!=='string' || !data.account.trim() || data.account.length>129 ||
        ![0,420,440].includes(data.queue) || !Number.isFinite(data.updated) ||
        !Array.isArray(data.games) || data.games.length>5 || !data.games.every((g:MatchSummary)=>
          typeof g.champion==='string' && typeof g.role==='string' && typeof g.win==='boolean' &&
          [g.kills,g.deaths,g.assists,g.started,g.queue].every(v=>Number.isSafeInteger(v) && v>=0))) return
    return overview(data.account,data.queue,data.games,data.updated)
  } catch {return}
}

export function totals(games:MatchSummary[]) {
  const wins=games.filter(g=>g.win).length
  const deaths=games.reduce((n,g)=>n+g.deaths,0)
  const takedowns=games.reduce((n,g)=>n+g.kills+g.assists,0)
  return {wins,losses:games.length-wins,rate:games.length?Math.round(100*wins/games.length):null,
    kda:!games.length?'—':deaths?(takedowns/deaths).toFixed(2):'零阵亡'}
}
