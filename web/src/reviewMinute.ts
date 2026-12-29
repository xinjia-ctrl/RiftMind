import {clock, segments, type Report} from './timeline.ts'
import {purchases} from './shop.ts'

export function declines(report:Report, from=0, to=Infinity) {
  const points=(report.trend??[]).filter(p=>p.seconds>=from && p.seconds<=to)
  return segments(points).flatMap(group=>group.slice(1).map((end,i)=>{
    const start=group[i]
    return {start,end,drop:start.goldDiff-end.goldDiff}
  })).filter(x=>x.drop>0).sort((a,b)=>b.drop-a.drop)
}

export function reviewMinute(report:Report, from:number, to:number) {
  const worst=declines(report,from,to)[0]
  if(!worst) return
  return summarizeMinute(report,worst)
}

export function summarizeMinute(report:Report,{start,end,drop}:ReturnType<typeof declines>[number]) {
  const gained=end.cs-start.cs
  const change=start.csDiff==null || end.csDiff==null ? null : end.csDiff-start.csDiff
  const opponent=change==null ? null : gained-change
  const buys=purchases(report.trades??[]).filter(t=>t.ms>=start.seconds*1000 && t.ms<end.seconds*1000)
  const times=[...new Set(buys.map(t=>clock(Math.floor(t.ms/1000))))]
  const deaths=report.deaths.filter(t=>t>=start.seconds && t<end.seconds)
  // Include nearby objectives, labelled separately from events inside the sample.
  const resources=report.events.flatMap((e,index)=>e.kind!=='DEATH' && e.seconds>=start.seconds &&
    e.seconds<end.seconds+30 ? [{index,after:e.seconds>=end.seconds}] : [])
  return {interval:clock(start.seconds)+'–'+clock(end.seconds),drop,
    own:gained>=0?gained:null, opponent:opponent!=null && opponent>=0?opponent:null,
    buys:buys.length,times,deaths,resources}
}

export function reviewQuestion(minute:NonNullable<ReturnType<typeof reviewMinute>>,role:string) {
  if(minute.deaths.length) return '回看阵亡前的最后一次接触，当时哪条撤退路线还可用？'
  const route=role==='JUNGLE'?'下一组野怪的位置和路线':role==='UTILITY'?'队友位置和视野覆盖':'兵线位置和双方补刀节奏'
  if(minute.buys) return '回看购买前后，核对'+route+'。购买记录无法确认回城时间或漏刀原因。'
  if(minute.resources.length) return '回看资源争夺前后的'+route+'，核对自己是否参与。'
  return '回看这段录像，核对'+route+'。'
}
