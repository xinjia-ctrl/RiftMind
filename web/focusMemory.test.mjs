import test from 'node:test'
import assert from 'node:assert/strict'
import {groups,recommend,trainingActionsFor,trainingFocus,historyForQueue} from './src/plan.ts'

const day=86_400_000
const now=Date.UTC(2026,11,28)
const profile={champion:'Gnar',role:'TOP',queue:420}
function group(fields={}){
  return groups([1,2,3].map(i=>({...profile,id:'live'+i,started:now-i,
    gap:-240,csDiff:-12,kp:32,early:false,multi:0,...fields})), '',now)[0]
}
function round(age,metric='gold',delta=-1){
  const finished=now-age*day
  const baseline=metric==='kp'?35:0
  return {...profile,start:finished-3,metric,baseline,results:[0,1,2].map(i=>({
    id:metric+'-'+age+'-'+i,started:finished-i,value:baseline+delta
  }))}
}
const recent=[round(1),round(4),round(7)]
const decide=(history,fields={})=>trainingFocus(group(fields),history,now)

test('historical lift requires three independent current rounds',()=>{
  assert.equal(recommend(group()).metric,'cs')
  const decision=decide(recent)
  assert.equal(decision.baselineMetric,'cs')
  assert.equal(decision.plan.metric,'gold')
  assert.equal(decision.memory.find(m=>m.metric==='gold').eligible,true)
  assert.deepEqual(decide([...recent].reverse()),decision)
  const duplicate=round(8)
  duplicate.results[0].id=recent[0].results[1].id
  for(const invalid of [duplicate,recent[0],round(-1),round(91),
    {...round(5),role:'JUNGLE'},{...round(6),champion:'Rumble'},
    {...round(8),results:round(8).results.slice(1)}]){
    assert.equal(decide([recent[0],recent[1],invalid]).plan.metric,'cs')
  }
  assert.equal(decide(historyForQueue(recent,440)).plan.metric,'cs')
})

test('decay suppresses stale losses and weighs a more recent recovery',()=>{
  const weights=decide([round(0),round(30),round(60)]).memory
  assert.equal(weights.find(m=>m.metric==='gold').mass,1.75)
  assert.equal(decide([round(45),round(50),round(55)]).plan.metric,'cs')
  assert.equal(decide([round(0,'gold',1),round(32),round(40)]).plan.metric,'cs')
  assert.equal(decide([round(0),round(2),round(45,'gold',1)]).plan.metric,'gold')
  assert.equal(decide([round(91)]).decision,'initial')
})

test('more recent recurrence wins without comparing raw units or bypassing safety',()=>{
  const history=[...recent,...[2,3,4.5].map(age=>round(age,'kp'))]
  assert.equal(decide(history).plan.metric,'kp')
  assert.equal(decide(history,{early:true}).plan.metric,'safe')
  assert.equal(decide(history,{objectives:1,exposed:true}).plan.metric,'ready')
  assert.equal(decide(history,{gap:200,kp:62}).plan.metric,'cs')
  assert.equal(decide([...recent,...[1,4,7].map(age=>({...round(age,'cs'),start:now-age*day-5}))]).plan.metric,'cs')
})

test('self-report changes the follow-up but cannot change the recommended metric',()=>{
  const ids=trainingActionsFor('gold','TOP').map(a=>a.id)
  const feedback=checkedActions=>decide([{...recent[0],checkedActions},...recent.slice(1)])
  assert.equal(feedback([]).followUp,undefined)
  assert.match(feedback(ids.slice(0,1)).followUp,/未勾选/)
  assert.match(feedback(ids).followUp,/回看一场录像/)
  assert.deepEqual(feedback(ids).plan,feedback([]).plan)
  assert.equal(decide([{...round(0,'gold',1),checkedActions:ids},round(1),round(2)]).followUp,undefined)
})
