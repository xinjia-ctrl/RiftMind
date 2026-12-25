import test from 'node:test'
import assert from 'node:assert/strict'
import {overview,restore,totals} from './src/home.ts'

const game={champion:'Gnar',role:'TOP',queue:420,started:100,win:true,kills:2,deaths:0,assists:4}
test('首页仅保留五场必要字段，刷新后不恢复完整阵容与报告',()=>{
  const data=overview(' A#JP ',420,Array(6).fill({...game,roster:{},id:'test'}),123)
  assert.equal(data.games.length,5)
  assert.deepEqual(data.games[0],game)
  assert.equal(data.account,'A#JP')
  assert.deepEqual(restore(JSON.stringify(data)),data)
})
test('忽略损坏的战绩摘要',()=>{
  for (const value of ['{',null,JSON.stringify(overview('A',0,[{...game,deaths:-1}],42))])
    assert.equal(restore(value),undefined)
})
test('总 KDA 按合计值计算，空记录和零阵亡不做除法',()=>{
  assert.equal(totals([]).rate,null)
  assert.equal(totals([game]).kda,'零阵亡')
  assert.deepEqual(totals([game,{...game,win:false,deaths:3}]),{wins:1,losses:1,rate:50,kda:'4.00'})
})
