import test from 'node:test'
import assert from 'node:assert/strict'
import {personal} from './src/personal.ts'
import {groups} from './src/plan.ts'

const rows=Array.from({length:11},(_,i)=>({id:'JP1_'+i,started:i+1,champion:'Gnar',role:'TOP',
  hasTen:true,early:i<3,gap:i===0?900:i===1?null:-100}))
const group=groups([...rows,rows[1],{...rows[1],id:'x',role:'JUNGLE'}])[0]
test('个人报告只汇总同英雄同位置最近十场，缺失经济差不填零',()=>{
  assert.deepEqual(personal(group,null,null),{champion:'Gnar',role:'TOP',games:10,early:2,
    compared:9,gap:-100,rank:null,topic:null,attempts:0,hits:0})
  assert.equal(personal({...group,games:[rows[1]]},null,null).gap,null)
})
test('只取同英雄最近打卡主题的五次，保留主力标记，不携带自由文本或账号',()=>{
  const attempts=Array.from({length:6},(_,at)=>({at,success:at>2}))
  const result=personal(group,[{id:'Gnar',rank:0,note:'private'}],[
    {ally:'Gnar',topic:'换血',text:'private',attempts},
    {ally:'Gnar',topic:'防抓',attempts:[{at:2,success:true}]},
    {ally:'Camille',topic:'兵线',attempts:[{at:10,success:false}]}])
  assert.equal(result.rank,0)
  assert.equal(result.topic,'换血')
  assert.equal(result.hits,3)
  assert.equal(result.attempts,5)
  assert.doesNotMatch(JSON.stringify(result),/private|JP1_|started/)
})
