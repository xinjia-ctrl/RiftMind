import test from 'node:test'
import assert from 'node:assert/strict'
import {agentEvents} from './src/agentEvents.ts'
async function collect(text,size){
  const bytes=new TextEncoder().encode(text)
  const events=agentEvents(new ReadableStream({start(controller){
    for(let i=0;i<bytes.length;i+=size) controller.enqueue(bytes.slice(i,i+size))
    controller.close()
  }}))
  const result=[]
  for await(const event of events) result.push(event)
  return result
}
test('复盘事件支持中文跨字节分片与多事件同包',async()=>{
  for(const size of [1,2048]){
    const result=await collect('event: facts\ndata: ["赵信"]\n\nevent: done\ndata: "回看第2场"\n\n',size)
    assert.deepEqual(result,[{type:'facts',data:['赵信']},{type:'done',data:'回看第2场'}])
  }
})
test('未收到终止事件的复盘不视为成功',async()=>{
  await assert.rejects(collect('event: step\ndata: "查询"\n\n',4))
  assert.equal((await collect('event: error\ndata: "样本不足"\n\n',5))[0].data,'样本不足')
})
test('角色进度、引用场次和最终练习依次到达',async()=>{
  const frames=[
    ['trace',{id:'4b9b8d23-6f23-4df3-aec1-8c6e2b7a3c10',mode:'ReAct'}],
    ['agent',{role:'战绩分析',detail:'3 场'}],
    ['agent',{role:'时间线核对',detail:'1 / 2 场可用'}],
    ['agent',{role:'战术分析',detail:'匹配 2 条攻略'}],
    ['citation',3],
    ['agent',{role:'训练规划',detail:'引用第3场攻略'}],
    ['done','第3场 · 赵信']
  ]
  const sse=frames.map(([type,data])=>'event: '+type+'\ndata: '+JSON.stringify(data)+'\n\n').join('')
  assert.deepEqual(await collect(sse,3),frames.map(([type,data])=>({type,data})))
})
