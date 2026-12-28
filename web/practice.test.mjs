import test from 'node:test'
import assert from 'node:assert/strict'
import { progress, readAttempts, recordAttempt } from './src/practice.ts'

test('旧目标和损坏记录不会计入自评', () => {
  assert.deepEqual(progress(readAttempts(undefined)), {count:0,hits:0})
  const valid = {at:10, success:false}
  assert.deepEqual(readAttempts([null, {}, {at:10,success:'false'}, {at:-1,success:true}, valid]), [valid])
})

test('只统计最近五次，撤销后补入前一次记录', () => {
  let rows = []
  for (const success of [true,true,false,true,false,false]) rows = recordAttempt(rows, success)
  assert.deepEqual(progress(rows), {count:5,hits:2})
  rows.shift()
  assert.deepEqual(progress(rows), {count:5,hits:3})
})

test('保留最新五十次，刷新后顺序不变', () => {
  let rows = []
  for (let i=1;i<=51;i++) rows = recordAttempt(rows, true, i)
  assert.equal(rows.length,50)
  assert.equal(rows[0].at,51)
  assert.equal(rows.at(-1).at,2)
  assert.deepEqual(readAttempts(JSON.parse(JSON.stringify(rows))), rows)
})


import {feedbackSummary} from './src/practice.ts'
test('反馈覆盖率和自评执行率使用不同分母',()=>{
  const summary=feedbackSummary([
    {source:'review',topic:'防抓',done:false,attempts:[{at:3,success:true},{at:2,success:false}]},
    {source:'review',topic:'团战',done:true,attempts:[]},
    {source:'review',topic:'防抓',done:false,attempts:[{at:1,success:true}]},
    {source:'manual',topic:'兵线',done:true,attempts:[{at:4,success:true}]}
  ])
  assert.equal(summary.recommendations,3)
  assert.equal(summary.withFeedback,2)
  assert.equal(summary.feedbackCoverage,67)
  assert.equal(summary.attempts,3)
  assert.equal(summary.executed,2)
  assert.equal(summary.executionRate,67)
  assert.equal(summary.completed,1)
  assert.deepEqual(summary.topics.map(x=>[x.topic,x.recommendations,x.attempts,x.executed,x.executionRate]),[
    ['防抓',2,3,2,67],['团战',1,0,0,null]
  ])
})

test('无复盘建议或无自评时不伪造执行率',()=>{
  assert.deepEqual(feedbackSummary([]),{
    recommendations:0,withFeedback:0,feedbackCoverage:null,
    attempts:0,executed:0,executionRate:null,completed:0,topics:[]
  })
  const summary=feedbackSummary([{source:'review',topic:'换血',done:false,attempts:[]}])
  assert.equal(summary.feedbackCoverage,0)
  assert.equal(summary.executionRate,null)
})
