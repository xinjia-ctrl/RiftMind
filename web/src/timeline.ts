export type Score={
  role:string; kills:number|null; deaths:number|null; assists:number|null
  cs:number|null; gold:number|null; damage:number|null; items:(number|null)[]
}
export type PickInfo={champion:string;team:number;score?:Score|null}
export type Roster=Record<number,PickInfo>
export type Moment={seconds:number;kind:string;killer:number;team:number;assists:number[];x:number|null;y:number|null}
export type Point={seconds:number;gold:number;cs:number;jungle:number;goldDiff:number|null;csDiff:number|null}
export type Takedown={seconds:number;actor:number;victim:number;kind:'KILL'|'ASSIST'}
export type Report={takedowns?:Takedown[]|null;trades?:import('./shop').Trade[]|null;points:Point[];trend?:Point[];deaths:number[];events:Moment[]}
export const clock=(s:number)=>Math.floor(s/60)+':'+String(s%60).padStart(2,'0')
export function side(e:Moment,player:number,roster:Roster) {
  const team=e.team || roster[e.killer]?.team
  const own=roster[player]?.team
  return !team || !own ? '归属未知' : team===own ? '我方' : '敌方'
}
export function project(e:Moment) {
  if (e.x==null || e.y==null || e.x<0 || e.y<0 || e.x>15000 || e.y>15000) return null
  return {left:e.x/150+'%',top:(15000-e.y)/150+'%'}
}
function decline(points:Point[]) {
  let drop=0, index=0
  for (let i=1;i<points.length;i++) {
    const a=points[i-1], b=points[i]
    if (a.goldDiff!=null && b.goldDiff!=null && a.goldDiff-b.goldDiff>drop) {
      drop=a.goldDiff-b.goldDiff
      index=i
    }
  }
  return index ? {a:points[index-1],b:points[index],drop} : null
}
export function dropWindow(points:Point[]) {
  const d=decline(points)
  return d && {from:d.a.seconds,to:d.b.seconds}
}
export function biggestDrop(points:Point[]) {
  const d=decline(points)
  return d ? {interval:clock(d.a.seconds)+'–'+clock(d.b.seconds),drop:d.drop} : null
}

export type Sample={reminder?:string;reminderMetric?:import('./plan').Metric;queue?:number;csDiff?:number|null;kp?:number|null;objectives?:number;secured?:number;exposed?:boolean;hasTen?:boolean;id:string;started:number;role:string;champion:string;early:boolean;gap:number|null;multi:number}
export function participation(game:{roster?:Roster;player?:number}) {
  const roster=game.roster, me=roster?.[game.player??0]
  if(!roster || !me?.team || me.score?.kills==null || me.score.assists==null) return null
  const team=Object.values(roster).filter(p=>p.team===me.team)
  if(team.length!==5 || team.some(p=>p.score?.kills==null)) return null
  const kills=team.reduce((n,p)=>n+p.score!.kills!,0)
  const joined=me.score.kills+me.score.assists
  return kills>0 && joined<=kills ? Math.round(100*joined/kills) : null
}
export function resources(report:Report,player:number,roster:Roster){
  const events=report.events.filter(e=>e.kind!=='DEATH' && side(e,player,roster)!=='归属未知')
  return {objectives:events.length,secured:events.filter(e=>side(e,player,roster)==='我方').length,
    exposed:events.some(e=>report.deaths.some(t=>t<e.seconds && e.seconds-t<=60))}
}
export function mergeSamples(rows:Sample[],sample:Sample) {
  const old=rows.find(r=>r.id===sample.id)
  const next=old?.reminder && !sample.reminder ? {...sample,reminder:old.reminder,reminderMetric:old.reminderMetric} : sample
  return [next,...rows.filter(r=>r.id!==sample.id)].sort((a,b)=>b.started-a.started).slice(0,50)
}
export function summarize(rows:Sample[]) {
  const gaps=rows.flatMap(r=>r.gap==null?[]:[r.gap])
  return {
    count:rows.length,early:rows.filter(r=>r.early).length,
    multi:rows.filter(r=>r.multi>0).length,compared:gaps.length,
    gap:gaps.length?Math.round(gaps.reduce((a,b)=>a+b,0)/gaps.length):null
  }
}

export function patchNote(game:string|null|undefined,guide:string) {
  const version=(v?:string|null)=>v?.match(/^(\d{1,3}\.\d{1,3})(?:\.\d{1,10}){0,3}$/)?.[1]
  if(!version(game)) return '对局版本未知，无法核对攻略适用性。'
  if(!version(guide)) return '攻略版本未知，无法核对攻略适用性。'
  if(version(game)===version(guide)) return ''
  return '对局版本 '+game+' 与攻略版本 '+guide+' 不一致。装备与技能建议仅供参考，请优先核对本局时间线。'
}
export function guideWarnings(games:{gamePatch?:string|null}[],cards:{number:number;patch:string}[]){
  return cards.map(card=>({
    number:card.number,note:patchNote(games[card.number-1]?.gamePatch,card.patch)
  })).filter(row=>row.note)
}
export type ReviewGame={gamePatch?:string|null;id:string;started:number;champion:string;opponent:string;role:string;player:number;
  roster:Roster;kills:number;deaths:number;assists:number;seconds:number}
export function evidence(game:ReviewGame,report:Report,rows:Sample[]) {
  const {champion,opponent,role,kills,deaths,assists}=game
  const past=rows.filter(r=>r.id!==game.id && r.started>0 && r.started<game.started &&
    r.champion===champion && r.role===role && (r.hasTen || r.gap!=null))
  const d=decline(report.points)
  const from=d?.a.seconds ?? 0
  const to=d?.b.seconds ?? Math.min(900,game.seconds)
  const events=report.events.filter(e=>e.seconds>=from && e.seconds<to)
  const csChange=d && d.a.csDiff!=null && d.b.csDiff!=null ? d.b.csDiff-d.a.csDiff : null
  const summary={champion,opponent,role,kills,deaths,assists,drop:d?.drop ?? 0,csChange,
    windowDeaths:events.filter(e=>e.kind==='DEATH').length,
    enemyObjectives:events.filter(e=>e.kind!=='DEATH' && side(e,game.player,game.roster)==='敌方').length,
    previous:past.length,previousEarly:past.filter(r=>r.early).length,early:report.deaths.some(t=>t<600)}
  return {summary,interval:clock(from)+'–'+clock(to),events}
}

// Keep gaps visible. A window needs four successive minute samples, not just two endpoints.
export function segments(points:Point[]) {
  const result:(Point & {goldDiff:number})[][]=[]
  for(const p of points){
    if(p.goldDiff==null) continue
    const last=result.at(-1)?.at(-1)
    if(!last || Math.floor(p.seconds/60)!==Math.floor(last.seconds/60)+1) result.push([])
    result.at(-1)!.push({...p,goldDiff:p.goldDiff})
  }
  return result
}
export function windows(points:Point[],events:Moment[]) {
  return segments(points).flatMap(group=>group.slice(3).map((end,i)=>{
    const start=group[i]
    const indices=events.flatMap((e,j)=>e.seconds>=start.seconds && e.seconds<end.seconds?[j]:[])
    const cs=start.csDiff==null || end.csDiff==null?null:end.csDiff-start.csDiff
    return {start,end,cs,indices,delta:end.goldDiff-start.goldDiff}
  }))
}
export function afterDeath(events:Moment[],player:number,roster:Roster) {
  let death=-1
  return events.flatMap((e,i)=>{
    if(e.kind==='DEATH'){death=i;return []}
    if(death<0 || side(e,player,roster)!=='敌方') return []
    const delay=e.seconds-events[death].seconds
    return delay>0 && delay<=60?[{death,objective:i,delay}]:[]
  })
}

export function enemyParticipants(event:Moment,player:number,roster:Roster) {
  const own=roster[player]?.team
  return [...new Set([event.killer,...event.assists])].filter(id=>
    own && roster[id]?.team && roster[id].team!==own)
}

export function deathReview(report:Report,game:Pick<ReviewGame,'player'|'roster'|'deaths'|'role'>) {
  const {events}=report
  const recorded=events.filter(e=>e.kind==='DEATH')
  const complete=recorded.length===game.deaths && recorded.length===report.deaths.length &&
    recorded.every((e,i)=>e.seconds===report.deaths[i])
  const links=complete?afterDeath(events,game.player,game.roster):[]
  const points=report.trend?.length?report.trend:report.points
  const deaths=events.flatMap((event,index)=>{
    if (event.kind!=='DEATH') return []
    const enemies=enemyParticipants(event,game.player,game.roster)
    const objectives=links.filter(link=>link.death===index)
    const time=event.seconds
    // Never substitute a future sample or silently skip a missing minute.
    const before=points.filter(p=>p.seconds<time && time-p.seconds<=60).at(-1)
    const after=points.find(p=>p.seconds>time && p.seconds-time<=60)
    const delta=before?.goldDiff!=null && after?.goldDiff!=null &&
      Math.floor(after.seconds/60)===Math.floor(before.seconds/60)+1
      ? after.goldDiff-before.goldDiff : null
    const early=time<600
    const advice=objectives.length
      ? '争夺资源前先确认视野和队友支援距离，落单时保留撤退路线。'
      : enemies.length>=2
        ? '接战前标记视野外的敌人，确认队友能否跟上，再决定是否交位移。'
        : early
          ? game.role==='JUNGLE'?'进河道或反野前检查相邻两路线权，提前选好撤退方向。':'换血前检查兵线、双方等级和敌方打野最后出现的位置。'
          : '进场前确认关键控制技能和自己的退出路线，结束后回看一次进场时机。'
    return [{index,time,start:Math.max(0,time-30),enemies,objectives,before,after,delta,early,advice}]
  })
  // Prefer an objective window, then an early multi-enemy event, then the first death.
  const priority=deaths.find(d=>d.objectives.length) ?? deaths.find(d=>d.early && d.enemies.length>=2) ?? deaths[0]
  return {deaths,complete,priority}
}
