import test from 'node:test'
import assert from 'node:assert/strict'
import {groups} from './src/plan.ts'
import {trend,recall,samplesForReport} from './src/memory.ts'
const game=(i,role='JUNGLE')=>({id:'JP1_'+i,started:i,champion:'XinZhao',role,mapId:11,hasTen:true,
  early:i<4,gap:i>3?200:-100,multi:0})
const rows=[1,2,3,4,5,6].map(i=>game(i))
test('同位置连续两组三场互不重叠，经济缺失时不推断差值',()=>{
  const data=groups([...rows,game(1),game(8,'TOP')])[0].games
  const t=trend(data)
  assert.equal(t.recent.early,0)
  assert.equal(t.prior.early,3)
  assert.equal(t.delta,300)
  assert.equal(trend(data.slice(1)).prior,null)
  assert.equal(trend([{...data[0],gap:null},...data.slice(1)]).delta,null)
})
test('只召回同英雄同位置、早于本批次且未出现在列表的对局，摘要不含标识符',()=>{
  const data=groups([...rows,game(8,'TOP'),game(9)])
  const result=recall(data,[game(5),game(6),{...game(1),started:7}])
  assert.deepEqual(result,[{champion:'XinZhao',role:'JUNGLE',games:3,early:2,compared:3,gap:0}])
  assert.deepEqual(recall(data,[game(1)]),[])
  assert.deepEqual(recall(data,[{...game(10),champion:'Gnar'}]),[])
})
test('保存只取有效时间线，按列表编号匹配，去重并按开局顺序写入计划',()=>{
  const sample={early:false,gap:null,multi:1}
  const result=samplesForReport([{number:4,sample},{number:2,sample},{number:2,sample},{number:3,sample:null},
    {number:1,sample},{number:10,sample}],rows,[game(1)])
  assert.deepEqual(result.map(g=>g.id),['JP1_2','JP1_4'])
  assert.equal(result[0].gap,null)
  assert.equal(result[0].mapId,undefined)
})
