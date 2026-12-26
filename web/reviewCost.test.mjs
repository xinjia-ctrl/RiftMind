import test from 'node:test'
import assert from 'node:assert/strict'
import {estimateCost} from './src/reviewCost.ts'
const usage={input:1200,output:250,models:3,missing:1}
test('按百万 Token 单价分别计算已知用量，允许显式零价',()=>{
  assert.equal(estimateCost(usage,2,4),'¥0.003400')
  assert.equal(estimateCost(usage,0,0),'¥0.000000')
})
test('未填、非法单价或全部缺失用量不显示零费用',()=>{
  for(const value of ['',-1,Infinity,NaN]) assert.equal(estimateCost(usage,value,3),'—')
  assert.equal(estimateCost({...usage,missing:3},2,4),'—')
  assert.equal(estimateCost(undefined,2,4),'—')
})
