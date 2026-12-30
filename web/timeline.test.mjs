import test from 'node:test'
import assert from 'node:assert/strict'
import {biggestDrop,mergeSamples,project,side,summarize} from './src/timeline.ts'

test('按实际采样点比较经济变化，缺失对位不补零',()=>{
  const points=[-275,-390,-1146].map((goldDiff,i)=>({seconds:300*(i+1),goldDiff}))
  assert.deepEqual(biggestDrop(points),{interval:'10:00–15:00',drop:756})
  points[1].goldDiff=null
  assert.equal(biggestDrop(points),null)
})
test('坐标以左下为原点，丢失或越界时不画点',()=>{
  assert.deepEqual(project({x:3000,y:12000}),{left:'20%',top:'20%'})
  assert.equal(project({x:null,y:null}),null)
  assert.equal(project({x:17000,y:100}),null)
})
test('资源归属优先使用事件阵营，缺失时使用击杀者阵营',()=>{
  const roster={1:{team:100},6:{team:200}}
  assert.equal(side({killer:6,team:200},1,roster),'敌方')
  assert.equal(side({killer:1,team:0},1,roster),'我方')
  assert.equal(side({killer:0,team:0},1,roster),'归属未知')
})
test('画像按对局去重、按时间截断并排除缺失经济差',()=>{
  const sample={id:'A',started:2,early:true,gap:-390,multi:2}
  const rows=mergeSamples([sample,{id:'B',started:1,gap:null,early:false,multi:0}],sample)
  assert.deepEqual(summarize(rows),{count:2,early:1,multi:1,compared:1,gap:-390})
  assert.equal(summarize([]).gap,null)
  const full=mergeSamples(Array.from({length:50},(_,i)=>({id:String(i),started:i+3})),sample)
  assert.equal(full.length,50)
  assert.equal(full.at(-1).started,3)
})

import {guideWarnings,patchNote,evidence} from './src/timeline.ts'
test('复盘只使用此前同英雄同位置记录，对齐经济和事件区间',()=>{
  const game={id:'this',champion:'XinZhao',role:'JUNGLE',started:100,seconds:1101,
    roster:{1:{team:100}},player:1,deaths:6,kills:3,assists:2}
  const points=[-275,-390,-1146].map((goldDiff,i)=>({goldDiff,csDiff:[4,1,-24][i],seconds:300*(i+1)}))
  const events=[331,683,785,921,1025,1096].map(seconds=>({seconds,kind:'DEATH'}))
  events.push({seconds:600,kind:'DRAGON',team:200},{seconds:900,kind:'HORDE',team:200})
  const row={champion:'XinZhao',role:'JUNGLE',early:true,gap:0,id:'old',started:50}
  const past=[row,{...row,started:150},{...row,id:'this'},{...row,role:'TOP'},{...row,gap:null}]
  const {summary,interval}=evidence(game,{points,events,deaths:[331]},past)
  assert.equal(interval,'10:00–15:00')
  assert.equal(summary.drop,756)
  assert.equal(summary.csChange,-25)
  assert.equal(summary.windowDeaths,2)
  assert.equal(summary.previous,1)
  assert.equal(summary.enemyObjectives,1)
  assert.ok(!('id' in summary || 'roster' in summary))
})
test('短局没有对位采样时不虚构经济差与补刀差',()=>{
  const r=evidence({seconds:350},{points:[],events:[],deaths:[]},[])
  assert.equal(r.interval,'0:00–5:50')
  assert.equal(r.summary.csChange,null)
  assert.equal(r.summary.drop,0)
})

import {afterDeath,segments,windows} from './src/timeline.ts'
test('三分钟窗口使用真实时间、补刀差与左闭右开事件范围',()=>{
  const points=[500,200,150,-100,700].map((goldDiff,i)=>({seconds:i*60+1,goldDiff,csDiff:i*2}))
  const spans=windows(points,[0,1,180,181,241].map(seconds=>({seconds})))
  assert.deepEqual(spans.map(w=>w.delta),[-600,500])
  assert.equal(spans[0].cs,6)
  assert.deepEqual(spans[0].indices,[1,2])
  assert.deepEqual(spans[1].indices,[2,3])
})
test('缺失对位或整帧时不跨缺口连接或计算变化',()=>{
  const points=[0,60,120,180,240].map(seconds=>({seconds,goldDiff:0,csDiff:null}))
  assert.equal(windows(points,[])[0].cs,null)
  assert.equal(windows(points.filter(p=>p.seconds!==120),[]).length,0)
  points[2].goldDiff=null
  assert.deepEqual(segments(points).map(s=>s.length),[2,2])
  assert.equal(windows(points,[]).length,0)
})
test('资源只归到最近一次阵亡，排除同秒、超过60秒、己方与归属未知',()=>{
  const death=seconds=>({kind:'DEATH',seconds})
  const dragon=(seconds,team=200)=>({kind:'DRAGON',seconds,team})
  const events=[dragon(3),death(4),dragon(4),death(12),dragon(13,100),dragon(14,0),dragon(15),dragon(72),dragon(73)]
  assert.deepEqual(afterDeath(events,1,{1:{team:100}}),[
    {death:3,objective:6,delay:3},{death:3,objective:7,delay:60}])
})

import {deathReview} from './src/timeline.ts'
const lossAt=seconds=>({kind:'DEATH',seconds,killer:6,assists:[6,7,7,2,0,9]})
const match={role:'JUNGLE',deaths:1,player:1,roster:{1:{team:100},2:{team:100},6:{team:200},7:{team:200}}}
test('阵亡参与者只计确认的敌方英雄，按相邻采样计算变化，保留零值',()=>{
  const trend=[{seconds:120,goldDiff:0},{seconds:181,goldDiff:-210}]
  const {deaths}=deathReview({events:[lossAt(150)],deaths:[150],trend},match)
  assert.deepEqual(deaths[0].enemies,[6,7])
  assert.equal(deaths[0].delta,-210)
  assert.equal(deaths[0].start,120)
})
test('缺帧、同秒、过期或未知阵营时不推算',()=>{
  const trend=[{seconds:60,goldDiff:200},{seconds:121,goldDiff:123},{seconds:180,goldDiff:42}]
  const {deaths}=deathReview({events:[lossAt(121)],deaths:[121],trend},{...match,roster:{}})
  assert.equal(deaths[0].before,undefined)
  assert.equal(deaths[0].delta,null)
  assert.deepEqual(deaths[0].enemies,[])
  const gap=deathReview({events:[lossAt(125)],deaths:[125],trend:[{seconds:69,goldDiff:1},trend[2]]},match)
  assert.equal(gap.deaths[0].delta,null)
})
test('资源窗口优先且只关联最近阵亡，记录不完整时禁用关联',()=>{
  const events=[lossAt(9),lossAt(30),{kind:'DRAGON',seconds:45,team:200}]
  const report={events,deaths:[9,30],points:[]}
  const result=deathReview(report,{...match,deaths:2})
  assert.equal(result.deaths[0].start,0)
  assert.equal(result.priority.index,1)
  assert.equal(result.priority.objectives[0].delay,15)
  const partial=deathReview(report,match)
  assert.equal(partial.complete,false)
  assert.equal(partial.deaths[1].objectives.length,0)
})
test('十分钟整不算前期，零阵亡不生成建议',()=>{
  assert.equal(deathReview({events:[lossAt(600)],deaths:[600],points:[]},match).deaths[0].early,false)
  assert.equal(deathReview({events:[],deaths:[],points:[]},{...match,deaths:0}).priority,undefined)
})

test('对局与攻略按主次版本比较，旧记录缺少版本时明确提示',()=>{
  assert.equal(patchNote('16.24','16.24.1'),'')
  assert.match(patchNote('16.2','16.24.1'),/不一致/)
  assert.match(patchNote(null,'16.24.1'),/未知/)
  assert.equal(patchNote('16.24.123.4','16.24.1'),'')
  assert.match(patchNote('16.24','invalid'),/攻略版本未知/)
  assert.match(patchNote('16.24x','16.24.1'),/对局版本未知/)
})

test('混合版本按原场次编号匹配，乱序卡片跳过同版，缺失版本保留提示',()=>{
  const games=[{gamePatch:'16.24'},{gamePatch:'16.23'},{}]
  const notes=guideWarnings(games,[3,1,2].map(number=>({number,patch:'16.24.1'})))
  assert.deepEqual(notes.map(row=>row.number),[3,2])
  assert.match(notes[0].note,/未知/)
  assert.match(notes[1].note,/16.23 与攻略版本 16.24.1 不一致/)
})
