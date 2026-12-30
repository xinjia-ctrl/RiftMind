import test from 'node:test'
import assert from 'node:assert/strict'
import {cloudChecks,evaluate} from './quality.mjs'

const game={id:'private-id',mapId:11,player:1,rival:6,roster:{1:{}},champion:'Gnar',opponent:'Camille',
  role:'TOP',seconds:1500,gamePatch:'16.24',win:true,deaths:0,kills:3,assists:3}
const action='回看第一次争夺，记录双方人数。'
const events=[['usage',[15,3]],['report',{rows:[{number:1,win:true,deaths:0}]}],
  ['card',{number:1,source:'Gnar/vs/Camille/2',exercise:action,patch:'16.24.1'}],
  ['usage',[20,4]],['citation',1],['done',action]].map(([type,data])=>({type,data}))
function mock(log){
  return async (path,body,cloud)=>{
    log.push([path,body,cloud])
    if(path==='riot/history')return {games:[game,game,{...game,id:'short'}],skipped:0,snapshot:'private-token'}
    if(path==='riot/review')return {points:body.id==='short'?[]:[{seconds:300},{seconds:600}],events:[],deaths:[]}
    if(path==='coach/review')return {patch:'16.24.1',advice:{source:{id:'Gnar/打法'},action}}
    if(path==='coach/agent')return events
    throw Error()
  }
}
test('真实评测默认离线选练习，短局和重复局单独处理，汇总不写入玩家信息',async()=>{
  const log=[]
  const result=await evaluate('private-name',false,mock(log))
  assert.equal(result.local.eligible,1)
  assert.equal(result.local.insufficientSamples,1)
  assert.equal(result.local.passed,true)
  assert.equal(log.some(row=>row[2]),false)
  assert.doesNotMatch(JSON.stringify(result),/private|Gnar|回看/)
})
test('仅显式允许时提交一次普通模式，失败不重试',async()=>{
  const log=[]
  const result=await evaluate('private-name',true,mock(log))
  assert.equal(result.cloud.passed,true)
  assert.deepEqual(result.cloud.tokens,[35,7])
  assert.deepEqual(log.filter(row=>row[2]).map(row=>row[1].react),[false])
  let attempts=0
  await assert.rejects(evaluate('private-name',true,async(...args)=>{
    if(args[2]){attempts++;throw Error('timeout')}
    return mock([])(...args)
  }))
  assert.equal(attempts,1)
})
test('回退、无引用、错配对手、错误阵亡和非候选答案不计通过',()=>{
  for(const change of [
    e=>e.unshift({type:'step',data:'选择无效，采用本地首项练习'}),
    e=>e.splice(4,1),e=>e[2].data.source='Gnar/vs/Ahri/2',e=>e[1].data.rows[0].deaths++,
    e=>e.at(-1).data='其他练习，记录一下'
  ]){
    const copy=structuredClone(events)
    change(copy)
    assert.equal(cloudChecks([game],copy).passed,false)
  }
})

test('零有效局和缺失核对动作不能过关，不发送云端请求',async()=>{
  for(const empty of [true,false]){
    const log=[]
    const result=await evaluate('private-name',true,async(...args)=>{
      const data=await mock(log)(...args)
      if(empty && args[0]==='riot/review')data.points=[]
      if(!empty && args[0]==='coach/review')data.advice.action='下次注意'
      return data
    })
    assert.equal(result.local.passed,false)
    assert.equal(result.cloud,undefined)
    assert.equal(log.some(row=>row[2]),false)
  }
})
