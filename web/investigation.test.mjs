import test from 'node:test'
import assert from 'node:assert/strict'
import {windowsFor,investigate} from './src/investigation.ts'

const point=(seconds,goldDiff,cs,csDiff)=>({seconds,goldDiff,cs,csDiff})
const trend=[point(300,120,25,3),point(360,80,30,1),point(420,-440,32,-5),point(600,-170,55,-7),
  point(960,350,85,2),point(1020,-460,91,3)]
const game={role:'BOTTOM',player:1,rival:6,deaths:0,roster:{1:{team:100,score:{kills:0,assists:0}},6:{team:200,score:{kills:1,assists:1}}}}
const report={points:[trend[0],trend[3]],trend,events:[{seconds:420,kind:'DRAGON',team:200,killer:6,assists:[]}],
  deaths:[],trades:[{kind:'BUY',ms:387000,undone:false}],takedowns:[
    {actor:6,victim:2,seconds:360,kind:'KILL'},{actor:6,victim:3,seconds:420,kind:'ASSIST'}]}
const {windows,primary}=windowsFor(report)

test('默认前期重点时段，另可核查全局最大回落，跳过缺失采样',()=>{
  assert.deepEqual(windows.map(w=>w.drop),[810,520,40])
  assert.equal(primary.drop,520)
  const a=investigate(report,game,primary)
  assert.equal(a.rivalVerified,true)
  assert.equal(a.minute.opponent,8)
  assert.deepEqual(a.findings.map(f=>f.status),['不支持','有记录','有记录','待核实','待核实'])
  assert.match(a.findings[1].detail,/6:00 击杀/)
  assert.doesNotMatch(a.findings[1].detail,/助攻/)
  assert.equal(a.resources[0].after,true)
  assert.equal(a.practice.metric,'cs')
  assert.match(a.practice.text,/对手参与击杀/)
  const other=investigate(report,game,windows[0])
  assert.equal(other.findings[1].status,'不支持')
  assert.equal(other.findings[2].status,'不支持')
  assert.equal(other.practice,undefined)
})
test('旧记录、缺少结算、助攻不全时不得排除对手参战',()=>{
  for(const r of [{...report,takedowns:null},{...report,takedowns:[]},{...report,takedowns:report.takedowns.slice(0,1)}])
    assert.equal(investigate(r,game,windows[0]).findings[1].status,'待核实')
  assert.equal(investigate(report,{...game,roster:{}},windows[0]).findings[1].status,'待核实')
  assert.match(investigate(report,{...game,role:'UTILITY'},primary).practice.text,/信号/)
})
test('时间线与结算不一致时禁用练习，自己被对手击杀不重复归因',()=>{
  const g={...game,deaths:1}
  const r={...report,events:[{kind:'DEATH',seconds:360,killer:6,assists:[]}],deaths:[362],
    takedowns:[{actor:6,victim:1,seconds:360,kind:'KILL'}]}
  assert.equal(investigate(r,g,primary).practice,undefined)
  const a=investigate({...r,deaths:[360]},g,primary)
  assert.match(a.findings[1].detail,/同一事件/)
  assert.equal(a.practice.metric,'safe')
})
