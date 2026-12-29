import {clock,deathReview,dropWindow,side,type Report,type Roster} from './timeline.ts'
import {declines,summarizeMinute} from './reviewMinute.ts'
import type {Metric} from './trainingMetrics.ts'

type Game={player:number;rival:number;roster:Roster;deaths:number;role:string}
type Window=ReturnType<typeof declines>[number]
type Finding={label:string;status:'有记录'|'不支持'|'待核实';detail:string}
type Practice={text:string;metric?:Metric}

// Keep the 6.2 default when available. Other minutes are explicitly selected.
export function windowsFor(report:Report) {
  const early=dropWindow(report.points)
  const windows=declines(report)
  const primary=early && windows.find(w=>w.start.seconds>=early.from && w.end.seconds<=early.to)
  return {windows,primary}
}

function complete(report:Report,game:Game,actor:number) {
  const score=game.roster[actor]?.score
  if(actor<=0 || !report.takedowns || !score || score.kills==null || score.assists==null) return false
  const rows=report.takedowns.filter(t=>t.actor===actor)
  return rows.filter(t=>t.kind==='KILL').length===score.kills &&
    rows.filter(t=>t.kind==='ASSIST').length===score.assists
}

export function investigate(report:Report,game:Game,w:Window) {
  const minute=summarizeMinute(report,w)
  const from=w.start.seconds,to=w.end.seconds
  const findings:Finding[]=[]
  const deathsVerified=deathReview(report,game).complete
  const died=minute.deaths.length>0
  const fights=(report.takedowns??[]).filter(t=>t.seconds>=from && t.seconds<to)
  const rival=fights.filter(t=>t.actor===game.rival)
  const own=fights.filter(t=>t.actor===game.player)
  const rivalVerified=complete(report,game,game.rival)
  const ownVerified=complete(report,game,game.player)
  const farm=minute.own==null || minute.opponent==null ? null : minute.opponent-minute.own
  findings.push({label:'本人阵亡',status:died?'有记录':deathsVerified?'不支持':'待核实',
    detail:died?minute.deaths.map(clock).join('、')+' 阵亡。回看此前的视野和撤退路线。':
      deathsVerified?'本段没有阵亡。上一段阵亡后的复活和赶路仍可能影响发育。':'时间线与结算未对齐，不能排除阵亡。'})
  findings.push({label:'对手击杀或助攻',status:rival.length?'有记录':rivalVerified?'不支持':'待核实',
    detail:rival.length?rival.map(t=>clock(t.seconds)+(t.kind==='KILL'?' 击杀':' 助攻')+
        (t.victim===game.player?'（你阵亡的同一事件）':'')).join('、')+'。具体赏金未知。':
      rivalVerified?'对手本段没有击杀或助攻。':'缺少完整的对手参战记录，无法判断。'})
  findings.push({label:'补刀数量落后',status:farm==null?'待核实':farm>0?'有记录':'不支持',
    detail:farm==null?'缺少可比补刀采样。':farm>0?'本段比对手少补 '+farm+' 刀。兵种和野怪价值不同，无法据此分配具体金额。':
      '本段补刀数量没有落后，仍需考虑兵种和野怪价值。'})
  findings.push({label:'回城与离线',status:'待核实',
    detail:minute.buys?minute.times.join('、')+' 有 '+minute.buys+' 笔未撤销购买。购买不等于回城，需从录像核实路线。':
      '没有可用购买记录，无法判断是否回城或离开原位置。'})
  const resources=minute.resources.map(r=>{
    const e=report.events[r.index]
    const owner=side(e,game.player,game.roster)
    return {...r,owner,credited:e.killer===game.player || e.assists.includes(game.player)}
  })
  const enemy=resources.some(r=>!r.after && r.owner==='敌方')
  if(resources.length) findings.push({label:'资源争夺',status:'待核实',detail:
    resources.every(r=>r.after)?'下列资源在采样结束后才被击杀，不能用击杀结果解释本段回落。':
      '资源归属可以确认到有阵营记录的事件。没有击杀或助攻记录也可能在附近，需回看走位。'})
  let practice:Practice|undefined
  if(deathsVerified && died) practice={
    text:game.role==='JUNGLE'?'进河道前看相邻两路位置，队友无法先到就换区。复盘时核对首次阵亡前的路线。':
      '前压前先找一条可用退路，敌方关键位置消失时后撤。复盘首次阵亡前是否保留了位移。',
    metric:minute.deaths.some(t=>t<600)?'safe':undefined}
  else if(deathsVerified && farm!=null && farm>0 && ['TOP','MIDDLE','BOTTOM','JUNGLE'].includes(game.role)) practice={
    text:game.role==='JUNGLE'?'抓人前标记下一组野怪，机会消失就回到刷野路线。复盘时对照同一时段的野怪补刀。':
      rival.length?'对手参与击杀时，回看你是在处理兵线、补给还是支援。下局离线前先标记对手去向，回线后对照双方补刀增量。':
      minute.buys?'下次补给前记录兵线位置，回线后对照双方补刀增量，检查是否错过进塔兵。':
      '离线前先确认下一波兵线去向，回线后对照双方补刀增量。',
    metric:to<=610?'cs':undefined}
  else if(deathsVerified && enemy) practice={text:'资源刷新前先看队友位置和入口视野，记录选择争夺或交换资源的依据。'}
  else if(deathsVerified && rival.length) practice={text:'对位英雄离开视野时标记去向，复盘对手参与击杀前是否及时发出信号。'}
  return {minute,findings,resources,own,deathsVerified,rivalVerified,ownVerified,practice}
}
