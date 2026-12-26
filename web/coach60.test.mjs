import test from 'node:test'
import assert from 'node:assert/strict'
import {participation,resources} from './src/timeline.ts'
import {average,baselineFor,groups,performance,recommend,track,validPlan} from './src/plan.ts'
import {samplesForReport,trainingSummary} from './src/memory.ts'
const roster=Object.fromEntries([1,2,3,4,5,6].map(i=>[i,{team:i===6?200:100,score:{kills:2,assists:3}}]))
const sample=(i,more={})=>({id:'JP1_'+i,started:i,queue:420,role:'TOP',champion:'Gnar',player:1,roster,mapId:11,
  hasTen:true,early:false,gap:30,multi:0,csDiff:-10,kp:35,objectives:2,secured:1,exposed:false,...more})
const group=(more={})=>groups([1,2,3].map(i=>sample(i,more)))[0]
test('参团率按己方五人统计，缺人、无击杀不推断',()=>{
  assert.equal(participation(sample(1)),50)
  assert.equal(participation(sample(1,{roster:{1:roster[1]}})),null)
  const zero=Object.fromEntries([1,2,3,4,5].map(i=>[i,{team:100,score:{kills:0,assists:0}}]))
  assert.equal(participation({roster:zero,player:1}),null)
})
test('资源归属可回退到击杀者，忽略未知归属和阵亡事件，60 秒边界包含',()=>{
  const events=[{kind:'DRAGON',seconds:660,killer:1},{kind:'DEATH',seconds:640,killer:6},
    {kind:'BARON_NASHOR',seconds:920,team:200},{kind:'HORDE',seconds:1030,killer:0}]
  assert.deepEqual(resources({events,deaths:[600]},1,roster),{objectives:2,secured:1,exposed:true})
  assert.equal(resources({events,deaths:[599,660,995]},1,roster).exposed,false)
})
test('推荐优先级与辅助限制，三场数据不齐不计算该项基线',()=>{
  assert.equal(recommend(group({early:true,exposed:true})).metric,'safe')
  assert.equal(recommend(group({exposed:true})).metric,'ready')
  assert.equal(recommend(group()).metric,'cs')
  assert.equal(recommend(group({csDiff:0,gap:-50})).metric,'gold')
  assert.equal(recommend(group({role:'UTILITY',gap:-500})).metric,'kp')
  assert.equal(baselineFor(group({objectives:0}),'ready'),null)
  assert.equal(baselineFor(group({role:'UTILITY'}),'cs'),null)
  assert.equal(baselineFor(group({kp:null}),'kp'),null)
})
test('旧画像和零次资源不补零，团队资源按事件加权',()=>{
  const data=performance([sample(1,{secured:3,objectives:3}),sample(2,{secured:0,objectives:1}),sample(3,{objectives:0})])
  assert.equal(data.total,4)
  assert.equal(data.won,3)
  assert.equal(data.dimensions.find(d=>d.metric==='ready').value,'2/2 场')
  assert.equal(performance([sample(1,{csDiff:undefined})]).dimensions.find(d=>d.metric==='cs').value,'暂无数据')
})
test('排位计划只认同模式，三场后比较均值，云端摘要不带对局编号',()=>{
  const plan={...recommend(group()),queue:420,start:10,results:[]}
  assert.equal(track(plan,sample(11,{queue:440})),plan)
  assert.equal(track(plan,sample(12,{csDiff:null})),plan)
  const end=[11,12,13].reduce((p,i)=>track(p,sample(i,{csDiff:i-13})),plan)
  assert.ok(validPlan(end))
  assert.equal(average('ready',[1,0,1]),2)
  const summary=trainingSummary(end,[sample(14)])
  assert.equal(summary.after,-1)
  assert.equal(summary.baseline,-10)
  assert.ok(!JSON.stringify(summary).includes('JP1_'))
  assert.equal(trainingSummary(end,[sample(14,{queue:440})]),undefined)
  assert.equal(validPlan({...end,metric:'kp',baseline:110}),false)
})
test('智能复盘导入与手动画像保留相同口径，回看不保存阵容',()=>{
  const [row]=samplesForReport([{number:1,sample:{early:false,multi:0,gap:30,csDiff:-10,objectives:2,secured:1,exposed:false}}],[sample(1)],[])
  assert.deepEqual([row.queue,row.kp,row.csDiff,row.secured,row.objectives,row.exposed],[420,50,-10,1,2,false])
  assert.equal(row.roster,undefined)
})
