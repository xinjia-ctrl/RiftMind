import test from 'node:test'
import assert from 'node:assert/strict'
import {reviewMinute,reviewQuestion} from './src/reviewMinute.ts'
import {dropWindow} from './src/timeline.ts'

const point=(seconds,goldDiff,cs,csDiff)=>({seconds,goldDiff,cs,csDiff})
const buy=(ms,undone=false)=>({ms,kind:'BUY',item:1036,undone})
test('比较同一窗口内连续分钟，排除撤销购买并分开标记之后的资源',()=>{
  const points=[point(300,50),point(600,-500),point(900,-600)]
  const {from,to}=dropWindow(points)
  const report={trend:[point(240,900),point(300,50),point(361,-10,42,-2),point(421,-420,45,-7),point(481,-440,50,-8)],
    trades:[buy(360999),buy(361000),buy(361800),buy(390000,true),buy(421000)],
    deaths:[421],events:[{seconds:360,kind:'DRAGON'},{seconds:365,kind:'HORDE'},{seconds:421,kind:'DEATH'},
      {seconds:422,kind:'DRAGON'},{seconds:451,kind:'HORDE'}]}
  const minute=reviewMinute(report,from,to)
  assert.deepEqual(minute,{interval:'6:01–7:01',drop:410,own:3,opponent:8,buys:2,times:['6:01'],deaths:[],
    resources:[{index:1,after:false},{index:3,after:true}]})
  assert.match(reviewQuestion(minute,'BOTTOM'),/无法确认回城/)
  assert.match(reviewQuestion(minute,'JUNGLE'),/野怪/)
  assert.match(reviewQuestion({...minute,deaths:[380]},'BOTTOM'),/撤退/)
})
test('缺采样不跨分钟，缺补刀差不填零，旧时间线不生成虚假交易',()=>{
  const a=point(300,40,20,null), b=point(360,-60,21,-2)
  const report={trend:[a,b],events:[],deaths:[]}
  assert.equal(reviewMinute(report,300,600).opponent,null)
  assert.equal(reviewMinute(report,300,600).buys,0)
  for(const trend of [undefined,[a,{...b,seconds:420}],[a,{...b,goldDiff:null}],[a,{...b,goldDiff:60}]])
    assert.equal(reviewMinute({...report,trend},300,600),undefined)
  assert.equal(dropWindow([a]),null)
})
