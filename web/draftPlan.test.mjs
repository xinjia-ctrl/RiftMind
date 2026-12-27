import test from 'node:test'
import assert from 'node:assert/strict'
import {draftPayload} from './src/draftPlan.ts'

const roles=id=>({Vi:'2',Syndra:'3',MissFortune:'4',LeeSin:'2'}[id])
const enemies=['Syndra','Vi','MissFortune']
const plan=(opponents,choice)=>draftPayload('Gnar','Udyr',1,['Caitlyn','JarvanIV','Orianna','Lulu'],opponents,choice,roles)
test('纳尔上路保留双方阵容，仅推测敌方其他位置的唯一打野',()=>{
  const input=plan(enemies)
  assert.equal(input.jungler,'Vi')
  assert.equal(input.inferred,true)
  assert.equal(input.allies.length,4)
  assert.equal(input.opponents.length,3)
  assert.equal(input.enemy,'Udyr')
  assert.equal(input.ally,'Gnar')
})
test('打野不明确时留空，手动选择和清空优先',()=>{
  assert.equal(plan([]).jungler,'')
  assert.equal(plan([...enemies,'LeeSin']).jungler,'')
  assert.equal(plan(enemies,'').jungler,'')
  assert.equal(plan(enemies,'Vi').inferred,false)
})
