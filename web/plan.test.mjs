import test from 'node:test'
import assert from 'node:assert/strict'
import {historyForQueue,formatDelta,groups,recommend,track,validPlan,completedTrend,weekly,recommendationFor,recommendationFeedbackSnapshot,recommendationOutcomesFor,trainingFocus,trainingActionsFor,trainingProfileFor} from './src/plan.ts'

const sample=(started,fields={})=>({id:'JP1_'+started,started,role:'JUNGLE',champion:'XinZhao',early:false,multi:0,gap:-300,...fields})
const rows=[sample(1),sample(2),sample(3,{early:true})]
const baseline=recommend(groups(rows)[0])
const plan={...baseline,start:10,results:[]}

test('按英雄和位置分组，排除重复、位置不明和缺失采样',()=>{
  const data=groups([...rows,sample(2),sample(4,{role:'TOP'}),sample(5,{gap:null}),sample(6,{role:'NONE'}),sample(7,{champion:'Gnar'})],'XinZhao')
  assert.deepEqual(data.map(g=>g.games.length),[3,1])
  assert.equal(recommend(data[1]),null)
  assert.equal(baseline.metric,'gold')
  assert.equal(baseline.baseline,-300)
})
test('最近三场两次前期阵亡优先练生存，辅助不追经济差',()=>{
  const focus=recommend(groups([...rows,sample(4,{early:true})])[0])
  assert.equal(focus.metric,'safe')
  assert.equal(focus.baseline,1)
  assert.equal(recommend(groups(rows.map(g=>({...g,role:'UTILITY'})))[0]).metric,'safe')
  assert.equal(recommend(groups([...rows,sample(4,{gap:null,hasTen:true})])[0]).metric,'safe')
})
test('开始前对局、其他位置、其他英雄与无对位数据均不计入经济计划',()=>{
  for (const row of [sample(9),sample(10),sample(11,{role:'TOP'}),sample(12,{champion:'Gnar'}),sample(13,{gap:null,hasTen:true})])
    assert.equal(track(plan,row),plan)
})
test('同一场只统计一次，晚于前三场的对局跳过，恢复时检查数据',()=>{
  const end=[13,11,11,12,14].reduce((p,i)=>track(p,sample(i,{gap:i})),plan)
  assert.deepEqual(end.results.map(r=>r.value),[11,12,13])
  assert.equal(plan.results.length,0)
  assert.ok(validPlan(JSON.parse(JSON.stringify(end))))
  assert.ok(!validPlan({...end,results:[null]}))
})
test('生存计划允许无对位的完整采样，短局不计入',()=>{
  const safe={...plan,metric:'safe',baseline:1}
  const next=track(safe,sample(11,{gap:null,hasTen:true}))
  assert.equal(next.results[0].value,1)
  assert.equal(track(next,sample(12,{gap:null})),next)
  assert.equal(track(next,sample(13,{early:true})).results[1].value,0)
})


test('跨轮趋势只汇总同英雄、同位置、同指标的完整计划，并按轮等权',()=>{
  const plan=(champion,role,metric,baseline,values,start)=>({
    champion,role,metric,baseline,start,results:values.map((value,i)=>({id:champion+start+i,started:start+i+1,value}))
  })
  const history=[
    plan('XinZhao','JUNGLE','gold',-300,[-150,-100,-50],100),
    plan('XinZhao','JUNGLE','gold',-100,[-150,-200,-100],200),
    plan('XinZhao','JUNGLE','safe',1,[1,1,0],300),
    plan('Gnar','TOP','gold',-500,[-100,-100,-100],400),
    {...plan('XinZhao','JUNGLE','gold',-200,[-100],500)}
  ]
  const trend=completedTrend(history,'XinZhao','JUNGLE')
  const gold=trend.find(x=>x.metric==='gold')
  assert.equal(gold.rounds,2)
  assert.equal(gold.improved,1)
  assert.equal(gold.declined,1)
  assert.equal(gold.before,-200)
  assert.equal(gold.after,-125)
  assert.equal(gold.delta,75)
  assert.equal(gold.lastDelta,-50)
  const safe=trend.find(x=>x.metric==='safe')
  assert.equal(safe.before,1)
  assert.equal(safe.after,2)
  assert.equal(safe.delta,1)
})

test('周报按传入的当前时间划分近七天与此前七天',()=>{
  const now=1_700_000_000_000,day=24*60*60*1000
  const games=[
    sample(now-day,{early:false,gap:100}),
    sample(now-2*day,{early:false,gap:100}),
    sample(now-3*day,{early:true,gap:100}),
    sample(now-8*day,{early:true,gap:-100}),
    sample(now-9*day,{early:true,gap:-100}),
    sample(now-10*day,{early:true,gap:-100})
  ]
  const report=weekly(games,'XinZhao',now)[0]
  assert.equal(report.recent.games.length,3)
  assert.equal(report.prior.games.length,3)
  assert.equal(report.safeDelta,67)
  assert.equal(report.goldDelta,200)
})


test('linked recommendation metadata is retained and validated on plans',()=>{
  const base={champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:-300,start:10,queue:420,
    before:[-300,-300,-300],results:[]}
  const linked={...base,recommendation:{id:'goal-1',topic:'防抓',text:'进河道前先确认两路线权。'}}
  assert.ok(validPlan(linked))
  assert.ok(validPlan(JSON.parse(JSON.stringify(linked))))
  assert.ok(!validPlan({...base,recommendation:{id:'',topic:'防抓',text:'建议'}}))
  assert.ok(!validPlan({...base,recommendation:{id:'goal-1',topic:'防抓',text:''}}))
  assert.ok(validPlan(base),'legacy plans without recommendation metadata remain readable')
})


test('只把同英雄、同位置、同指标的未完成复盘建议关联到训练计划',()=>{
  const plan={champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:-200,start:100,results:[]}
  const goals=[
    {id:'done',source:'review',done:true,ally:'XinZhao',role:'JUNGLE',metric:'gold',topic:'防抓',text:'已完成'},
    {id:'manual',source:'manual',done:false,ally:'XinZhao',role:'JUNGLE',metric:'gold',topic:'其他',text:'手动目标'},
    {id:'role',source:'review',done:false,ally:'XinZhao',role:'TOP',metric:'gold',topic:'兵线',text:'其他位置'},
    {id:'metric',source:'review',done:false,ally:'XinZhao',role:'JUNGLE',metric:'safe',topic:'防抓',text:'其他指标'},
    {id:'match',source:'review',done:false,ally:'XinZhao',role:'JUNGLE',metric:'gold',topic:'防抓',text:'进河道前确认两路线权。'}
  ]
  assert.deepEqual(recommendationFor(goals,plan),{
    id:'match',topic:'防抓',text:'进河道前确认两路线权。'
  })
  assert.equal(recommendationFor(goals.slice(0,4),plan),undefined)
})


test('归档时只快照与训练建议 ID 对应的自评执行情况',()=>{
  const goal={id:'goal-1',attempts:[{at:1,success:true},{at:2,success:false},{at:3,success:true}]}
  assert.deepEqual(recommendationFeedbackSnapshot(goal,'goal-1',100),{
    attempts:3,executed:2,capturedAt:100
  })
  assert.equal(recommendationFeedbackSnapshot(goal,'other-goal',100),undefined)
  assert.equal(recommendationFeedbackSnapshot(undefined,'goal-1',100),undefined)
  assert.equal(recommendationFeedbackSnapshot(goal,undefined,100),undefined)
})

test('训练建议反馈快照校验执行次数、总次数和时间',()=>{
  const base={champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:-300,start:10,queue:420,
    before:[-300,-300,-300],results:[11,12,13].map((started,i)=>({id:'g'+i,started:started+10,value:-200}))}
  const feedback={attempts:3,executed:2,capturedAt:100}
  assert.ok(validPlan({...base,recommendation:{id:'goal-1',topic:'防抓',text:'进河道前确认视野',feedback}}))
  assert.ok(!validPlan({...base,recommendation:{id:'goal-1',topic:'防抓',text:'建议',feedback:{...feedback,executed:4}}}))
  assert.ok(!validPlan({...base,recommendation:{id:'goal-1',topic:'防抓',text:'建议',feedback:{...feedback,attempts:51}}}))
  assert.ok(!validPlan({...base,recommendation:{id:'goal-1',topic:'防抓',text:'建议',feedback:{...feedback,capturedAt:0}}}))
})


test('建议效果按当前英雄、位置、主题和指标汇总，且每条建议只取最新反馈快照',()=>{
  const make=(id,topic,metric,baseline,values,start,feedback,champion='XinZhao',role='JUNGLE')=>({
    champion,role,metric,baseline,start,
    results:values.map((value,i)=>({id:id+'-'+i,started:start+i+1,value})),
    recommendation:{id,topic,text:'训练建议',...(feedback?{feedback}:{})}
  })
  const history=[
    make('g1','防抓','gold',-300,[-200,-100,-100],100,{attempts:2,executed:1,capturedAt:200}),
    make('g1','防抓','gold',-250,[-150,-150,-100],200,{attempts:4,executed:3,capturedAt:300}),
    make('g2','防抓','gold',-100,[-150,-150,-150],300,{attempts:0,executed:0,capturedAt:250}),
    make('g4','防抓','gold',-100,[-100,-100,-100],350,undefined),
    make('g3','防抓','safe',1,[1,1,1],400,{attempts:1,executed:1,capturedAt:450}),
    make('other','防抓','gold',-500,[-100,-100,-100],500,undefined,'Gnar','TOP'),
    {...make('partial','防抓','gold',-100,[-50],600,undefined),results:[{id:'partial',started:601,value:-50}]}
  ]
  const rows=recommendationOutcomesFor(history,'XinZhao','JUNGLE')
  const gold=rows.find(row=>row.metric==='gold')
  assert.equal(gold.rounds,4)
  assert.equal(gold.improved,2)
  assert.equal(gold.unchanged,1)
  assert.equal(gold.declined,1)
  assert.equal(gold.recommendations,3)
  assert.equal(gold.feedbackRecommendations,1)
  assert.equal(gold.attempts,4)
  assert.equal(gold.executed,3)
  assert.equal(gold.executionRate,75)
  assert.equal(rows.find(row=>row.metric==='safe').rounds,1)
})


test('训练重点结合最近一轮历史给出继续训练或切换原因',()=>{
  const group=groups(rows)[0]
  const completed=(metric,baseline,values,start)=>({
    champion:group.champion,role:group.role,metric,baseline,start,
    results:values.map((value,i)=>({id:'history-'+start+'-'+i,started:start+i+1,value}))
  })
  const decide=history=>trainingFocus(group,history,100)
  const initial=decide([])
  assert.equal(initial.decision,'initial')
  assert.equal(initial.plan.metric,'gold')
  const improved=decide([completed('gold',-500,[-300,-300,-300],20)])
  assert.equal(improved.decision,'continue')
  assert.match(improved.reason,/有所改善/)
  const declined=decide([completed('gold',-100,[-300,-300,-300],30)])
  assert.equal(declined.decision,'continue')
  assert.match(declined.reason,/有所下降/)
  const switched=decide([completed('cs',-10,[-5,-5,-5],40)])
  assert.equal(switched.decision,'switch')
  assert.match(switched.reason,/调整为10 分钟对位经济差/)
  const otherHero=completed('gold',-500,[-100,-100,-100],50)
  otherHero.champion='Gnar'
  assert.equal(decide([otherHero]).decision,'initial')
})


test('不同训练指标提供具体、可赛后核对的动作',()=>{
  for(const metric of ['safe','ready','cs','gold','kp']){
    const actions=trainingActionsFor(metric,'JUNGLE')
    assert.equal(actions.length,3)
    assert.equal(new Set(actions.map(action=>action.id)).size,3)
    assert.ok(actions.every(action=>action.title && action.detail && action.review))
  }
  assert.match(trainingActionsFor('safe','JUNGLE')[0].detail,/开野/)
  assert.match(trainingActionsFor('ready','TOP')[1].detail,/边路/)
})

test('训练计划只接受当前指标对应的自评动作 ID，并兼容旧计划',()=>{
  const base={champion:'XinZhao',role:'JUNGLE',metric:'safe',baseline:2,start:10,results:[]}
  assert.ok(validPlan(base))
  assert.ok(validPlan({...base,checkedActions:['safe-route']}))
  assert.ok(!validPlan({...base,checkedActions:['not-a-real-action']}))
  assert.ok(!validPlan({...base,checkedActions:['safe-route','safe-route']}))
  assert.ok(!validPlan({...base,checkedActions:'safe-route'}))
})


test('长期训练画像按英雄位置和指标独立分析，三轮后才判断趋势',()=>{
  const make=(metric,delta,start,champion='XinZhao',role='JUNGLE')=>({
    champion,role,metric,baseline:metric==='gold'?0:2,start,
    results:[0,1,2].map(i=>({id:metric+'-'+start+'-'+i,started:start+i,value:(metric==='gold'?0:2)+delta}))
  })
  const history=[
    make('gold',-100,10),make('gold',-80,20),make('gold',-60,30),
    make('cs',100,40),make('cs',100,50),make('cs',100,60),
    make('safe',0,70),make('safe',0,80),
    make('gold',500,90,'Gnar','TOP')
  ]
  const profile=trainingProfileFor(history,'XinZhao','JUNGLE')
  const gold=profile.find(item=>item.metric==='gold')
  const cs=profile.find(item=>item.metric==='cs')
  const safe=profile.find(item=>item.metric==='safe')
  assert.equal(gold.status,'needs_attention')
  assert.equal(gold.rounds,3)
  assert.equal(gold.declined,3)
  assert.equal(cs.status,'improving')
  assert.equal(cs.improved,3)
  assert.equal(safe.status,'accumulating')
  assert.equal(safe.rounds,2)
  assert.equal(profile[0].metric,'gold')
})

test('长期训练画像忽略未完成计划和其他英雄位置',()=>{
  const complete={champion:'XinZhao',role:'JUNGLE',metric:'gold',baseline:0,start:1,
    results:[1,2,3].map(id=>({id:String(id),started:id,value:-100}))}
  const partial={...complete,start:2,results:complete.results.slice(0,2)}
  assert.deepEqual(trainingProfileFor([partial,{...complete,champion:'Gnar'},complete],'XinZhao','JUNGLE').map(x=>x.rounds),[1])
})

test('队列筛选不把混合队列和旧记录算进单双排，变化量保留单位',()=>{
  const all=[plan,{...plan,queue:0},{...plan,queue:420},{...plan,queue:440}]
  assert.deepEqual(historyForQueue(all,420),[all[2]])
  assert.deepEqual(historyForQueue(all,440),[all[3]])
  assert.deepEqual(historyForQueue(all,0),all)
  assert.equal(formatDelta('ready',2/3),'+0.7 场')
  assert.equal(formatDelta('kp',-2),'-2 个百分点')
})

test('长期画像只在当前多项弱点间提升反复下降项的优先级',()=>{
  const group=groups(rows.map(r=>({...r,csDiff:-12})))[0]
  const history=[1,2,3].map(start=>({...plan,start,metric:'gold',baseline:0,
    results:rows.map(r=>({id:start+"-"+r.id,started:start+10+r.started,value:-100}))}))
  assert.equal(trainingFocus(group,history.slice(1),100).plan.metric,'cs')
  const decision=trainingFocus(group,history,100)
  assert.equal(decision.plan.metric,'gold')
  assert.match(decision.reason,/至少两轮下降/)
  assert.equal(trainingFocus(group,history.map(p=>({...p,role:'TOP'})),100).plan.metric,'cs')
  const changed=fields=>({...group,games:group.games.map(g=>({...g,...fields}))})
  assert.equal(trainingFocus(changed({early:true}),history,100).plan.metric,'safe')
  assert.equal(trainingFocus(changed({gap:50}),history,100).plan.metric,'cs')
})

import {rateMatch,matchFeedback,drillFor} from './src/plan.ts'
test('逐局自评独立于指标，合并其他场次，拒绝过期覆盖并允许撤销',()=>{
  const p={...plan,results:[{id:'a',started:11,value:-200},{id:'b',started:12,value:10},{id:'c',started:13,value:30}]}
  assert.ok(validPlan(p))
  assert.equal(matchFeedback(p).rated,0)
  const first=rateMatch(p,p,'b',true)
  assert.equal(rateMatch(first,p,'b',false),undefined)
  assert.equal(rateMatch(first,{...first,start:9},'b',false),undefined)
  const both=rateMatch(first,p,'a',false)
  assert.deepEqual(matchFeedback(both),{rated:2,executed:1,yes:'+10 金',no:'-200 金'})
  const undone=rateMatch(both,both,'a')
  assert.deepEqual(undone.results[0],p.results[0])
  assert.equal(matchFeedback(undone).rated,1)
  assert.ok(!validPlan({...p,results:[{...p.results[0],executed:'false'}]}))
  assert.deepEqual(matchFeedback({...p,metric:'safe',results:[{value:0,executed:true},{value:1,executed:true}]}),
    {rated:2,executed:2,yes:'1/2 场零阵亡',no:undefined})
})
test('仅近期两轮重复执行同一动作且指标都未提高才建议换动作',()=>{
  const round=start=>({...plan,start,results:[1,2,3].map(i=>({id:String(start+i),started:start+i,value:-400,executed:i!==3}))})
  const group=groups(rows)[0]
  const first=round(10),second=round(20)
  const decide=(a,b,now=100)=>trainingFocus(group,[a,b],now).alternative
  const next=decide(first,second)
  assert.ok(next)
  assert.notEqual(next.detail,drillFor(first))
  assert.equal(decide(first,{...second,baseline:-500}),undefined)
  assert.equal(decide(first,{...second,queue:440}),undefined)
  assert.equal(decide(first,{...second,drill:'另一动作'}),undefined)
  assert.equal(decide(first,first),undefined)
  assert.equal(decide(first,second,31*86400000),undefined)
  assert.equal(decide(first,rateMatch(second,second,'21',false)),undefined)
})

test('四场的 24 种导入顺序都选最早三场，同时间按 ID，保留已评分名单',()=>{
  function permutations(ids){
    return ids.length?ids.flatMap(id=>permutations(ids.filter(n=>n!==id)).map(rest=>[id,...rest])):[[]]
  }
  const orders=permutations([11,12,13,14])
  assert.equal(orders.length,24)
  for(const order of orders){
    for(const tie of [false,true]){
      const result=[...order,11].reduce((p,n)=>track(p,sample(n,{started:tie?11:n,gap:n})),plan)
      assert.deepEqual(result.results.map(r=>r.value),[11,12,13])
    }
  }
  const full=[12,13,14].reduce((p,n)=>track(p,sample(n)),plan)
  for(const executed of [true,false]){
    const rated={...full,results:full.results.map((r,i)=>i===2?{...r,executed}:r)}
    assert.equal(track(rated,sample(11)),rated)
  }
  assert.equal(track(full,sample(11,{role:'TOP'})),full)
})
