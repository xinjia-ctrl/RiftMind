import {test} from 'node:test'
import assert from 'node:assert/strict'
import {fixture} from './src/demo.ts'
import {overview} from './src/home.ts'
import {matchState,resolveMatch,resultFor,roundState} from './src/journey.ts'

const {game}=fixture(0)
const summary=overview('user',420,[game],10).games[0]
const plan={champion:game.champion,role:game.role,queue:420,metric:'safe',start:1,baseline:1,
  results:[{id:'older',started:2,value:0},{id:game.id,started:game.started,value:1}]}
test('摘要只定位唯一的峡谷对局，拒绝按列表顺序、英雄或日期猜测',()=>{
  assert.equal(resolveMatch(summary,[{...game,started:4},game]),game)
  assert.equal(resolveMatch(summary,[game,{...game,id:'other'}]),undefined)
  for(const changed of [{mapId:12},{queue:440},{player:0},{role:'MIDDLE'},{win:true},{kills:9},{deaths:8},{assists:0}])
    assert.equal(resolveMatch(summary,[{...game,...changed}]),undefined)
})
test('按对局和开局时间匹配本轮记录，已评价场次不会再次推荐',()=>{
  assert.equal(matchState(game,[],plan),'本轮待自评')
  assert.equal(roundState(plan,[game]).next,game)
  assert.equal(roundState(plan,[game]).pending,2)
  for(const changed of [{queue:440},{id:'other'},{started:4},{role:'MIDDLE'},{champion:'Vi'}])
    assert.equal(resultFor(plan,{...game,...changed}),undefined)
  const rated={...plan,results:plan.results.map(r=>({...r,executed:false}))}
  assert.equal(matchState(game,[],rated),'本轮未执行')
  assert.equal(roundState(rated,[game]).next,undefined)
  assert.equal(roundState(rated,[game]).label,'还需 1 场')
})
