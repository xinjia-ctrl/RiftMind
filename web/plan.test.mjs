import test from 'node:test'
import assert from 'node:assert/strict'
import {groups,recommend,track,validPlan} from './src/plan.ts'

const sample=(started,fields={})=>({id:'JP1_'+started,started,role:'JUNGLE',champion:'XinZhao',early:false,multi:0,gap:-300,...fields})
const rows=[sample(1),sample(2),sample(3,{early:true})]
const baseline=recommend(groups(rows)[0])
const plan={...baseline,start:10,results:[]}

test('按英雄和位置分组，排除重复、位置不明和缺失采样',()=>{
  const data=groups([...rows,sample(2),sample(4,{role:'TOP'}),sample(5,{gap:null}),sample(6,{role:'NONE'}),sample(7,{champion:'Gnar'})],'XinZhao')
  assert.deepEqual(data.map(g=>g.games.length),[3,1])
  assert.equal(recommend(data[1]),null)
  assert.equal(baseline.metric,'gold')
  assert.equal(baseline.baseline,-300)
})
test('最近三场两次前期阵亡优先练生存，辅助不追经济差',()=>{
  const focus=recommend(groups([...rows,sample(4,{early:true})])[0])
  assert.equal(focus.metric,'safe')
  assert.equal(focus.baseline,1)
  assert.equal(recommend(groups(rows.map(g=>({...g,role:'UTILITY'})))[0]).metric,'safe')
  assert.equal(recommend(groups([...rows,sample(4,{gap:null,hasTen:true})])[0]).metric,'safe')
})
test('开始前对局、其他位置、其他英雄与无对位数据均不计入经济计划',()=>{
  for (const row of [sample(9),sample(10),sample(11,{role:'TOP'}),sample(12,{champion:'Gnar'}),sample(13,{gap:null,hasTen:true})])
    assert.equal(track(plan,row),plan)
})
test('同一场只统计一次，三场后冻结，恢复时检查数据',()=>{
  const end=[13,11,11,12,14].reduce((p,i)=>track(p,sample(i,{gap:i})),plan)
  assert.deepEqual(end.results.map(r=>r.value),[11,12,13])
  assert.equal(plan.results.length,0)
  assert.ok(validPlan(JSON.parse(JSON.stringify(end))))
  assert.ok(!validPlan({...end,results:[null]}))
})
test('生存计划允许无对位的完整采样，短局不计入',()=>{
  const safe={...plan,metric:'safe',baseline:1}
  const next=track(safe,sample(11,{gap:null,hasTen:true}))
  assert.equal(next.results[0].value,1)
  assert.equal(track(next,sample(12,{gap:null})),next)
  assert.equal(track(next,sample(13,{early:true})).results[1].value,0)
})
