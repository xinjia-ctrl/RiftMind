import test from 'node:test'
import assert from 'node:assert/strict'
import {advance,demo,fixture} from './src/demo.ts'
import {focusFor,importIssue,latestRift,sampleFor,matchingReports} from './src/focus.ts'
import {average,exclusion,groups,recommend,startPlan,track,validPlan} from './src/plan.ts'
import {mergeSamples} from './src/timeline.ts'

test('choose the newest usable Rift game without reordering the match numbers',()=>{
  const {game}=fixture(0)
  const feed=[{...game,id:'old',started:1},{...game,mapId:12,started:10},{...game,player:0,started:8},game]
  assert.equal(latestRift(feed),game)
  assert.equal(feed[0].id,'old')
  assert.equal(latestRift(feed.slice(1,3)),undefined)
})

test('review links a 30 second replay to the actual event and neighbouring samples',()=>{
  const {game,report}=fixture(0)
  const tip=focusFor(game,report)
  assert.deepEqual([tip.metric,tip.event,tip.start,tip.end],['safe',0,372,402])
  assert.match(tip.fact,/2 人.*\+70.*-110/)
  const row=sampleFor(game,report)
  assert.equal(row.multi,1)
  const list=mergeSamples(mergeSamples([],{...row,reminder:tip.action}),row)
  assert.equal(list.length,1)
  assert.equal(list[0].reminder,tip.action)
  const attached={...report,events:[...report.events,{kind:'DRAGON',team:200,seconds:1555,killer:7,assists:[]}]}
  const objective=focusFor(game,attached)
  assert.equal(objective.event,2)
  assert.equal(objective.metric,'ready')
  assert.match(objective.fact,/28 秒后/)
})

test('incomplete evidence never becomes invented advice or a training point',()=>{
  const {game,report}=fixture(0)
  for(const bad of [{...report,deaths:[]},{...report,events:[]},{...report,deaths:[1,2,3]}]){
    assert.equal(sampleFor(game,bad),undefined)
    assert.equal(focusFor(game,bad).action,undefined)
  }
  const noTen={...report,points:[]}
  const row=sampleFor(game,noTen)
  assert.ok(focusFor(game,noTen).action)
  assert.equal(groups([row]).length,0)
  assert.match(importIssue(row,[],20),/10 分钟/)
  assert.equal(focusFor({...game,deaths:0},{...noTen,events:[],deaths:[]}).action,undefined)
  assert.equal(sampleFor({...game,mapId:12},report),undefined)
  assert.equal(importIssue(row,[row],20),'已在画像中')
  assert.equal(importIssue(undefined,[],20),'时间线与结算不一致')
  assert.match(importIssue({...row,hasTen:true},Array.from({length:50},(_,i)=>({id:String(i),started:i+10})),100),/50 场/)
})

test('negative CS uses the 10 minute sample, never assigned to a support',()=>{
  const {game,report}=fixture(1)
  assert.equal(focusFor(game,report).metric,'cs')
  assert.match(focusFor(game,report).fact,/-3.*-14/)
  assert.notEqual(focusFor({...game,role:'UTILITY'},report).metric,'cs')
})

test('a frozen baseline and exclusion reasons survive import, replay and old storage',()=>{
  const {rows}=demo(1)
  const group=groups(rows)[0]
  assert.equal(startPlan(groups(rows.slice(0,2))[0],'cs',420,6),null)
  assert.equal(startPlan(group,'cs',440,6),null)
  const plan=startPlan(group,'cs',420,6)
  assert.deepEqual(plan.before,[-10,-12,-14])
  assert.equal(plan.baseline,-12)
  assert.ok(validPlan({...plan,before:undefined}))
  assert.ok(!validPlan({...plan,before:[-100,-10,-12]}))
  const next={...rows[2],id:'new',started:7,csDiff:-8}
  for(const [change,reason] of [
    [{started:6},'计划开始前的对局'],[{champion:'Gnar'},'英雄不同'],[{role:'JUNGLE'},'位置不同'],
    [{queue:440},'队列不同'],[{csDiff:null},'缺少目标指标']
  ]){
    const row={...next,...change}
    assert.equal(exclusion(plan,row),reason)
    assert.equal(track(plan,row),plan)
  }
  assert.equal(exclusion(plan,next,6),'开局时间无效')
  assert.equal(groups([next],'',6).length,0)
  const t=track(plan,next)
  assert.equal(exclusion(t,next),'已计入本轮')
  assert.equal(track(t,next),t)
  assert.deepEqual(t.before,[-10,-12,-14])
  assert.ok(validPlan(JSON.parse(JSON.stringify(t))))
})

for(const [index,metric,before,after] of [[0,'safe',1,2],[1,'cs',-12,-4],[2,'safe',1,1]]){
  test('isolated simulation '+index+' can complete three games and archive',()=>{
    const state=demo(index)
    if(index===0){
      assert.equal(recommend(groups(state.rows)[0]),null)
      advance(state)
      assert.equal(state.saved,true)
      assert.equal(state.rows.length,1)
      advance(state)
      advance(state)
    }
    if(index===2){
      assert.equal(state.blocked,true)
      assert.equal(state.rows.length,2)
      advance(state)
      assert.equal(state.blocked,false)
    }
    advance(state)
    assert.equal(state.plan.metric,metric)
    assert.equal(state.plan.baseline,before)
    for(let i=1;i<=3;i++){
      advance(state)
      assert.equal(state.plan.results.length,i)
      assert.ok(validPlan(state.plan))
    }
    assert.equal(average(metric,state.plan.results.map(r=>r.value)),after)
    assert.equal(exclusion(state.plan,{id:'extra'}),'本轮已满')
    advance(state)
    assert.equal(state.archived,true)
    assert.equal(demo(index).plan,null)
  })
}

test('background samples must match account, queue and map before import',()=>{
  const {game,report}=fixture(1)
  const state={query:{riotId:'Test#JP1'},reports:[
    {game,timeline:report},{game:{...game,queue:440},timeline:report},
    {game:{...game,mapId:12},timeline:report}
  ]}
  assert.equal(matchingReports(state,'',0).length,0)
  assert.equal(matchingReports(state,'Other#JP1',420).length,0)
  assert.equal(matchingReports(state,' test#jp1 ',0).length,2)
  assert.deepEqual(matchingReports(state,'TEST#JP1',420),[state.reports[0]])
})
