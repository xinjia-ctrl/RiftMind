import test from 'node:test'
import assert from 'node:assert/strict'
import {groups} from './src/plan.ts'
import {trend,recall,samplesForReport,trainingSummary,rememberLesson} from './src/memory.ts'
const game=(i,role='JUNGLE')=>({id:'JP1_'+i,started:i,champion:'XinZhao',role,mapId:11,queue:420,hasTen:true,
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

test('历史只比较此前六场，缺少经济时只保留完整窗口，汇总不含对局编号',()=>{
  const history=groups([...rows,game(3),{...game(7),gap:null,multi:2},game(8),game(9,'TOP')])
  const [m]=recall(history,[game(8)])
  assert.deepEqual(m.windows,{recentEarly:0,priorEarly:2,recentGold:null,priorGold:0,multi:1})
  assert.equal(m.games,7)
  assert.ok(!JSON.stringify(m).includes('JP1_'))
  assert.equal(recall(history,[game(6)])[0].windows,undefined)
})
test('仅附加相同英雄位置的计划，未完成不算结果，拒绝重复样本',()=>{
  const plan={champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:-180,start:1,
    results:[2,3,4].map(i=>({id:'JP1_'+i,started:i,value:i*20}))}
  assert.deepEqual(trainingSummary(plan,[game(7)]),{champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:-180,count:3,after:60})
  assert.equal(trainingSummary({...plan,results:plan.results.slice(0,2)},[game(7)]).after,null)
  assert.equal(trainingSummary(plan,[game(7,'TOP')]),undefined)
  assert.equal(trainingSummary(plan,[{...game(7),champion:'Gnar'}]),undefined)
  assert.equal(trainingSummary({...plan,results:[plan.results[0],plan.results[0]]},[game(7)]),undefined)
  const safe={...plan,metric:'safe',baseline:1,results:plan.results.map((r,i)=>({...r,value:i===2?0:1}))}
  assert.equal(trainingSummary(safe,[game(7)]).after,2)
})
test('本批练习只保留三条，按场次方向去重，排除无引用或未知类型',()=>{
  const card={hero:'纳尔',source:'Gnar/vs/Camille/2'}
  let list=[]
  for(const number of [1,2,3,4,2]) list=rememberLesson(list,'练习'+number,{...card,number})
  assert.deepEqual(list.map(x=>x.number),[2,4,3])
  assert.equal(list[0].kind,'对线')
  assert.equal(rememberLesson(list,'无引用'),list)
  assert.equal(rememberLesson(list,'未知',{...card,number:1,source:'Gnar/未知'}),list)
})

import {priorGames,preference,strength} from './src/recall.ts'
import {practiceMemory} from './src/memory.ts'
const day=86400000
const current=game(100*day)
const ago=(days,extra={})=>({...game(current.started-days*day),...extra})

test('同模式召回按开局时间截断，排除本场、未来、过期、缺失和重复记录',()=>{
  const data=[current,ago(-1),ago(91),ago(90),ago(3),ago(3),ago(2,{queue:440}),
    ago(4,{hasTen:false}),ago(5,{id:current.id}),ago(6,{queue:undefined}),ago(7,{role:'TOP'})]
  assert.deepEqual(priorGames(data,current),[ago(3),ago(90)])
  assert.deepEqual(priorGames(data,{...current,queue:undefined}),[])
  assert.equal(priorGames(Array.from({length:15},(_,i)=>ago(i+1)),current).length,10)
})
test('不足三场或证据衰减时拒绝自动建议，手动偏好不伪装成历史判断',()=>{
  for(const past of [[ago(1,{early:true})],[ago(60),ago(61),ago(62)]]){
    assert.equal(strength(past,current.started),'不足')
    assert.equal(practiceMemory(past,current,'auto').metric,undefined)
    assert.deepEqual(recall(groups(past),[current]),[])
  }
  assert.equal(practiceMemory([],current,'ready').metric,'ready')
  assert.equal(practiceMemory(rows,current,'off'),undefined)
  assert.equal(preference(null),'auto')
  assert.equal(preference('constructor'),'off')
})
test('新证据修正旧建议，混合队列不能合成一份历史',()=>{
  const old=[4,5,6].map(i=>ago(i,{early:true}))
  const past=[1,2,3].map(i=>ago(i,{csDiff:-15})).concat(old)
  assert.equal(practiceMemory(old,current,'auto').metric,'safe')
  const updated=practiceMemory(past,current,'auto')
  assert.deepEqual([updated.confidence,updated.metric,updated.prior.early,updated.recent.early],['较充分','cs',3,0])
  assert.deepEqual(recall(groups(past),[current,{...current,queue:440}]),[])
})
