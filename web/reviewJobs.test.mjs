import test from 'node:test'
import assert from 'node:assert/strict'
import {reviewEvents,receiptKey,currentJob,saveJob,clearJob,restoreReceipt,cancelReview} from './src/reviewJobs.ts'

const signal=new AbortController().signal
function mock(t,results){
  const calls=[]
  t.mock.method(globalThis,'fetch',async(path,options)=>{
    calls.push([path.split('/jobs')[1],JSON.parse(options.body)])
    const result=results.shift()
    if(result instanceof Error) throw result
    if(typeof result==='number') return new Response('',{status:result})
    return Response.json(result)
  })
  return calls
}
const partial={state:'running',next:1,events:[{type:'step',data:'规划'}]}
const done={state:'done',next:2,events:[{type:'done',data:'练习'}]}
async function collect(query,delays=[]){
  const rows=[]
  for await(const event of reviewEvents('id',query,signal,()=>{},async ms=>{delays.push(ms)})) rows.push(event)
  return rows
}
test('丢失提交回执及读取失败只重读，游标不回退，事件不重复',async t=>{
  const calls=mock(t,[Error('断线'),partial,503,done])
  const query={question:'复盘'}
  assert.deepEqual(await collect(query),[...partial.events,...done.events])
  assert.deepEqual(calls,[['',{id:'id',query}],['/read',{id:'id',after:0}],['/read',{id:'id',after:1}],['/read',{id:'id',after:1}]])
})
test('恢复从头读取原任务，不创建新任务；停止任务走单独接口',async t=>{
  const calls=mock(t,[{...done,events:[...partial.events,...done.events]},done])
  assert.equal((await collect(undefined)).length,2)
  await cancelReview('id')
  assert.deepEqual(calls.map(c=>c[0]),['/read','/cancel'])
})
test('退避重试有上限，4xx 与非法游标不重试',async t=>{
  const calls=mock(t,[500,502,503,500,429,{...partial,next:2}])
  const delays=[]
  await assert.rejects(collect({},delays))
  assert.deepEqual(delays,[500,1000,2000])
  await assert.rejects(collect({}),e=>e.status===429)
  await assert.rejects(collect(undefined),/游标/)
  assert.equal(calls.length,6)
})
test('任务入口隔离账号、参与者和场次顺序，旧记录保留 10 分钟',t=>{
  const g={id:'JP1_1',player:3},other={id:'JP1_2',player:4}
  const key=receiptKey(' a#jp ',[g,other])
  assert.notEqual(key,receiptKey('b#jp',[g,other]))
  assert.notEqual(key,receiptKey('a#jp',[other,g]))
  assert.notEqual(key,receiptKey('a#jp',[{...g,player:4},other]))
  const job={id:'id',react:true,started:Date.now()}
  const store=new Map([[key,JSON.stringify(job)]])
  globalThis.sessionStorage={getItem:k=>store.get(k),removeItem:k=>store.delete(k)}
  t.after(()=>{delete globalThis.sessionStorage})
  assert.deepEqual(restoreReceipt(key),job)
  store.set(key,JSON.stringify({...job,started:Date.now()-600001}))
  assert.equal(restoreReceipt(key),undefined)
  assert.equal(store.size,0)
})
test('按提交时的队列恢复，Redis 回执保留 24 小时，本地和未知队列保留 10 分钟',t=>{
  const now=Date.now()
  t.mock.method(Date,'now',()=>now)
  const store=new Map()
  globalThis.sessionStorage={getItem:k=>store.get(k),removeItem:k=>store.delete(k)}
  t.after(()=>{delete globalThis.sessionStorage})
  for(const [mode,ttl] of [['redis',86_400_000],['local',600_000],['unknown',600_000]]){
    const job={id:'id',react:false,mode,started:now-ttl+1}
    store.set('key',JSON.stringify(job))
    assert.deepEqual(restoreReceipt('key'),job)
    store.set('key',JSON.stringify({...job,started:now-ttl}))
    assert.equal(restoreReceipt('key'),undefined)
    assert.equal(store.has('key'),false)
  }
})

test('回执跨战绩批次恢复，保留原顺序并隔离玩家和迟到清理',t=>{
  const store=new Map()
  globalThis.sessionStorage={getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v),removeItem:k=>store.delete(k)}
  t.after(()=>{delete globalThis.sessionStorage})
  const key=ids=>receiptKey('a#jp',ids.map(id=>({id,player:1})))
  const job={id:'old',react:true,started:Date.now(),batch:key([1,2])}
  saveJob(' A#JP ',job)
  for(const ids of [[1,2],[2,1],[3,1]])assert.deepEqual(currentJob('a#jp',key(ids)),job)
  assert.equal(currentJob('other',receiptKey('other',[])),undefined)
  const newer={...job,id:'new'}
  saveJob('a#jp',newer)
  clearJob('a#jp',job)
  assert.deepEqual(currentJob('a#jp',key([2])),newer)
  clearJob('a#jp',newer)
  assert.equal(store.size,0)
})
