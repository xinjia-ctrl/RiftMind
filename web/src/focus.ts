import {clock,deathReview,participation,resources,type Sample,type Report,type ReviewGame} from './timeline.ts'
import {positions,validStart,actionFor,type Metric} from './plan.ts'

export type Game = ReviewGame & {mapId:number;queue:number;win:boolean;cs:number;rival:number}
export type Focus = {
  title:string
  fact:string
  question:string
  action?:string
  metric?:Metric
  event?:number
  start?:number
  end?:number
}
export const isRift=(g:Game)=>g.mapId===11 && Number.isInteger(g.player) && g.player>=1 && g.player<=10
export function latestRift(games:Game[]){
  return games.filter(isRift).sort((a,b)=>b.started-a.started)[0]
}

export function sampleFor(g:Game,r:Report):Sample|undefined {
  if(!isRift(g)) return
  const deaths=deathReview(r,g)
  if(!deaths.complete) return
  const ten=r.points.find(p=>p.seconds>=600 && p.seconds<660)
  return {id:g.id,started:g.started,champion:g.champion,role:g.role,queue:g.queue,
    early:r.deaths.some(t=>t<600),hasTen:!!ten,gap:ten?.goldDiff??null,csDiff:ten?.csDiff??null,
    kp:participation(g),multi:deaths.deaths.filter(d=>d.enemies.length>=2).length,
    ...resources(r,g.player,g.roster)}
}

// A sampling interval is evidence for replay, never proof of a player's intent.
export function focusFor(g:Game,r:Report):Focus {
  const events=deathReview(r,g)
  if(!events.complete) return {
    title:'阵亡记录无法核对',fact:events.deaths.length===g.deaths && r.deaths.length===g.deaths
      ? '阵亡时间和事件明细不一致。'
      : `结算为 ${g.deaths} 次阵亡，时间线摘要为 ${r.deaths.length} 次，明细有 ${events.deaths.length} 次。`,
    question:'本局只展示已读到的事件，不生成训练结论。'
  }
  const d=events.priority
  const ten=r.points.find(p=>p.seconds>=600 && p.seconds<660)
  const farm=Object.hasOwn(positions,g.role) && g.role!=='UTILITY'
  if(d && (d.objectives.length || d.early || !farm || ten?.csDiff==null || ten.csDiff>=0)){
    const objective=d.objectives[0]
    const facts=[]
    if(d.enemies.length) facts.push(`敌方有 ${d.enemies.length} 人参与这次击杀。`)
    if(objective) facts.push(`${objective.delay} 秒后，敌方拿到史诗野怪。`)
    if(d.delta!=null && d.before && d.after)
      facts.push(`${clock(d.before.seconds)} 至 ${clock(d.after.seconds)}，对位经济差从 ${signed(d.before.goldDiff!)} 变为 ${signed(d.after.goldDiff!)} 金。`)
    const metric=objective?'ready':d.early?'safe':undefined
    return {
      title:`${clock(d.time)} 阵亡${objective?'后，敌方拿到资源':''}`,event:d.index,start:d.start,end:d.time,
      fact:facts.join('')||'这是时间线记录的首次阵亡。',
      question:objective?'回看进河道前，队友能否先到，入口有没有视野？':'回看接战前的 30 秒。当时能看见哪些敌人，还留有退路吗？',
      metric,action:metric?actionFor(metric,g.role):d.advice
    }
  }
  if(ten && farm) {
    const five=r.points.find(p=>p.seconds>=300 && p.seconds<360)
    const metric=ten.csDiff!=null && ten.csDiff<0 ? 'cs' : ten.goldDiff!=null && ten.goldDiff<0 ? 'gold' : undefined
    if(metric) {
      const unit=metric==='cs'?'刀':'金'
      const diff=(p:typeof ten)=>metric==='cs'?p.csDiff:p.goldDiff
      const earlier=five && diff(five)!=null
      return {
        title:`${clock(ten.seconds)} 比对位少 ${Math.abs(diff(ten)!)} ${unit}`,
        fact:earlier?`${clock(five.seconds)} 的差值为 ${signed(diff(five)!)} ${unit}，到 ${clock(ten.seconds)} 变为 ${signed(diff(ten)!)} ${unit}。`:'仅根据第 10 分钟对位采样，无法判断差距从何时开始。',
        question:g.role==='JUNGLE'?'回看这段时间，支援后能否顺路回到野区？':'回看这段时间，回城或支援时兵线在哪里？',
        start:earlier?five.seconds:undefined,end:ten.seconds,metric,action:actionFor(metric,g.role)
      }
    }
  }
  if(!ten)return {title:'缺少 10 分钟采样',fact:'可查看已有事件，暂不计算本场训练指标。',question:'试试其他场次。'}
  return {
    title:'前 10 分钟零阵亡',fact:'本局没有记录到前期阵亡。单场结果不能代表长期水平。',
    question:'回看第一次主动接战，哪些信息帮助你判断是否安全？',metric:'safe',action:actionFor('safe',g.role)
  }
}
export const signed=(n:number)=>(n>0?'+':'')+n

export function sampleIssue(s:Sample,now:number) {
  if (!s.hasTen && s.gap==null) return '缺少 10 分钟采样'
  if (!Object.hasOwn(positions,s.role)) return '位置未知'
  if (!validStart(s.started,now)) return '开局时间无效'
  return ''
}

export function importIssue(s:Sample|undefined,rows:Sample[],now:number) {
  if(!s)return '时间线与结算不一致'
  const existing=rows.find(r=>r.id===s.id)
  if(existing?.queue!=null)return '已在画像中'
  if(!existing && rows.length>=50 && s.started<=Math.min(...rows.map(r=>r.started)))return '超出最近 50 场'
  return sampleIssue(s,now)
}

type StoredReport={game:Game;timeline:Report}
export function matchingReports(
  state:{query:{riotId:string}|null;reports:StoredReport[]}|undefined,account:string,queue:number
){
  const key=account.trim().toLowerCase()
  if(!key || state?.query?.riotId.trim().toLowerCase()!==key) return []
  return state.reports.filter(({game})=>isRift(game) && (!queue || game.queue===queue))
    .sort((a,b)=>a.game.started-b.game.started)
}
