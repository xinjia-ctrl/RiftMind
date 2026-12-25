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

import {evidence} from './src/timeline.ts'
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
