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
