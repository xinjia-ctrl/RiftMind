import test from 'node:test'
import assert from 'node:assert/strict'
import {beforeEvent,milestones} from './src/shop.ts'
const trade=(ms,item,kind='BUY',undone=false)=>({ms,item,kind,undone,matched:false})
test('事件前只取最近三笔未撤销购买，排除同秒、出售及撤销操作',()=>{
  const rows=[trade(1,1),trade(2,2),trade(3,3),trade(4,4,'BUY',true),trade(5,4,'UNDO_BUY'),
    trade(6,1,'SELL'),trade(7,1,'UNDO_SELL'),trade(9999,5),trade(10000,6),trade(10999,7)]
  assert.deepEqual(beforeEvent(rows,10).map(t=>t.item),[2,3,5])
})
test('大件只记录首次有效购买，缺少价格时不猜测',()=>{
  const rows=[trade(0,1,'BUY',true),trade(2,2),trade(3,1),trade(4,1),trade(5,3)]
  assert.deepEqual(milestones(rows,{1:{gold:{total:2000}},2:{gold:{total:1999}}}),[rows[2]])
})
