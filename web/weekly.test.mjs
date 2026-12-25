import test from 'node:test'
import assert from 'node:assert/strict'
import {weekly,eligibleSample,track} from './src/plan.ts'
const day=86400000, now=20*day
const game=(age,overrides={})=>({id:'JP1_'+age,started:now-age*day,role:'TOP',champion:'Gnar',
  hasTen:true,early:age>=7,multi:0,gap:age>=7?-200:100,...overrides})

test('滚动周报按开局时间分期，排除未来、重复和跨位置记录',()=>{
  const rows=[0,1,2,2,7,8,9,14,-1].map(n=>game(n))
  rows.push(game(3,{role:'JUNGLE'}),game(4,{champion:'Camille'}),game(5,{role:'NONE'}))
  const result=weekly(rows,'Gnar',now)
  assert.equal(result.length,2)
  assert.equal(result[0].recent.games.length,3)
  assert.equal(result[0].prior.games.length,3)
  assert.equal(result[0].safeDelta,100)
  assert.equal(result[0].goldDelta,300)
  assert.equal(result[1].focus,null)
})
test('经济缺测不按零计算，样本不足时不比较',()=>{
  const [g]=weekly([game(1),game(2),game(3,{gap:null}),game(7),game(8),game(9)],'',now)
  assert.equal(g.recent.gold,100)
  assert.equal(g.goldDelta,null)
  assert.equal(g.safeDelta,100)
  assert.equal(weekly([game(8)],'',now).length,0)
})
test('自动收录过滤重复、缺采样、未知位置、超出保留范围和未来开局',()=>{
  for(const row of [undefined,game(1),game(0,{role:'NONE'}),game(0,{hasTen:false}),game(-1)])
    assert.equal(eligibleSample(row,[game(1)],now),false)
  assert.equal(eligibleSample(game(2),Array.from({length:50},(_,i)=>game(i/50)),now),false)
  assert.equal(eligibleSample(game(0,{gap:null}),[],now),true)
})
test('按开局顺序同步只计入计划开始后前三场有效对局',()=>{
  const plan={champion:'Gnar',role:'TOP',start:now-5*day,baseline:0,metric:'safe',results:[]}
  const result=[5,4,3,2,1].map(n=>game(n)).reduce(track,plan)
  assert.deepEqual(result.results.map(r=>r.id),['JP1_4','JP1_3','JP1_2'])
})
