import test from 'node:test'
import assert from 'node:assert/strict'
import {board} from './src/scoreboard.ts'

const pick=(team,role,gold)=>({team,champion:'Gnar',score:{role,gold,cs:123,damage:null}})
const roster={1:pick(100,'TOP',8000),2:pick(100,'JUNGLE',9000),6:pick(200,'JUNGLE',7000),7:pick(200,'TOP',8500)}
test('以查询玩家为我方，按位置排序并保留零差和缺失值',()=>{
  const {teams,diff}=board(roster,7,1)
  assert.deepEqual(teams.map(t=>t.players.map(p=>p.id)),[[7,6],[1,2]])
  assert.deepEqual(diff.map(d=>d.value),[500,0,null])
  assert.equal(board(roster,1,7).diff[0].value,-500)
})
test('不比较位置不明、同队、位置冲突或多人同位置的阵容',()=>{
  for(const rival of [0,2,6]) assert.equal(board(roster,1,rival).diff,null)
  assert.equal(board({...roster,9:pick(200,'TOP',5000)},1,7).diff,null)
  assert.equal(board({1:pick(100,'',1),6:pick(200,'',2)},1,6).diff,null)
})
test('旧快照和缺失玩家均安全降级',()=>{
  assert.equal(board({1:{champion:'Gnar',team:100}},1,6).diff,null)
  assert.deepEqual(board({},1,6).teams,[])
})
