import test from 'node:test'
import assert from 'node:assert/strict'
import {runQueue,delay} from './src/sync.ts'

test('逐场执行且单局缺失不阻断后续',async()=>{
  const trace=[]
  const jobs=[1,2,3].map(n=>async()=>{
    trace.push(n)
    await Promise.resolve()
    trace.push(-n)
    if(n===2) return {status:404,retry:0}
  })
  await runQueue(jobs,new AbortController().signal,n=>trace.push('done'+n))
  assert.deepEqual(trace,[1,-1,'done1',2,-2,'done2',3,-3,'done3'])
})
test('中途关闭后不启动下一场',async()=>{
  const c=new AbortController()
  await runQueue([async()=>c.abort(),async()=>assert.fail()],c.signal,()=>assert.fail())
})
test('限流停止当前队列，遵守更长的等待时间',async()=>{
  const failure={status:429,retry:240}
  const result=await runQueue([async()=>failure,async()=>assert.fail()],new AbortController().signal,()=>assert.fail())
  assert.equal(delay(result),240000)
  assert.equal(delay({status:429,retry:12}),180000)
})
test('认证失效停止；服务瞬时故障继续等待',()=>{
  for(const status of [401,403,503]) assert.equal(delay({status,retry:0}),0)
  assert.equal(delay({status:502,retry:0}),180000)
})
