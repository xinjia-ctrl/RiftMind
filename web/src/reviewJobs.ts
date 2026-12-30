import {sessionData,personal,username} from './account.ts'
type Page={state:string;next:number;events:{type:string;data:any}[]}
export type QueueMode='local'|'redis'|'unknown'
export type Receipt={id:string;react:boolean;started:number;mode?:QueueMode;batch?:string}

// Use the queue at submission. Legacy receipts and unconfirmed modes keep the original window.
export function receiptWindow(mode?:QueueMode){
  return mode==='redis'
    ? {ms:24*60*60_000,label:'24 小时'}
    : {ms:10*60_000,label:'10 分钟'}
}
export class JobError extends Error {
  readonly status:number
  constructor(status:number){
    super(({400:'复盘参数无效。',403:'请从本机页面发起复盘。',404:'未找到任务，可能已过期或服务已重启。请先确认上次调用情况。',
      409:'任务编号冲突，请检查原任务。',429:'复盘队列或记录已满，请稍后再试。'} as Record<number,string>)[status] ?? '无法读取任务，请检查本地服务。')
    this.status=status
  }
}
export function receiptKey(account:string,games:{id:string;player:number}[]){
  return 'rm.job.v1.'+JSON.stringify([account.trim().toLowerCase(),games.map(g=>[g.id,g.player])])
}
const jobStore=()=>username?personal():sessionData()
const slot=(account:string)=>'rm.job.v2.'+account.trim().toLowerCase()
export function currentJob(account:string,batch:string){
  const active=restoreReceipt(slot(account))
  if(active)return active
  const legacy=restoreReceipt(batch)
  if(legacy)return {...legacy,batch}
}
export function saveJob(account:string,job:Receipt){
  jobStore().setItem(slot(account),JSON.stringify(job))
}
export function clearJob(account:string,job:Receipt){
  // A late response must not erase a more recent receipt.
  const keys=[slot(account)]
  if(typeof job.batch==='string' && job.batch.startsWith('rm.job.v1.'))keys.push(job.batch)
  for(const key of keys){
    if(key && restoreReceipt(key)?.id===job.id)jobStore().removeItem(key)
  }
}
export function restoreReceipt(key:string){
  try{
    const value=JSON.parse(jobStore().getItem(key)??'null')
    if(typeof value?.id==='string' && typeof value.react==='boolean' && Number.isFinite(value.started) && value.started<=Date.now() && Date.now()-value.started<receiptWindow(value.mode).ms)
      return value as Receipt
    if(value!=null)jobStore().removeItem(key)
  }catch{ /* session storage is optional */ }
}
function wait(ms:number,signal:AbortSignal){
  return new Promise<void>((resolve,reject)=>{
    signal.throwIfAborted()
    const abort=()=>{clearTimeout(timer);reject(signal.reason)}
    const timer=setTimeout(()=>{signal.removeEventListener('abort',abort);resolve()},ms)
    signal.addEventListener('abort',abort,{once:true})
  })
}
async function request(path:string,body:object,signal:AbortSignal):Promise<Page>{
  const response=await fetch('/api/v1/coach/agent/jobs'+path,{method:'POST',
    signal:AbortSignal.any([signal,AbortSignal.timeout(8000)]),headers:{'Content-Type':'application/json','X-RiftMind-Cloud':'1'},
    body:JSON.stringify(body)})
  if(!response.ok) throw new JobError(response.status)
  return response.json()
}
export function cancelReview(id:string){
  return request('/cancel',{id,after:0},new AbortController().signal)
}
// Only the first call may submit. A lost acknowledgement is reconciled with a read.
export async function* reviewEvents(id:string,query:object|undefined,signal:AbortSignal,
    status:(text:string)=>void,delay=wait){
  let after=0,failures=0
  let submit=query!==undefined
  while(true){
    signal.throwIfAborted()
    let page:Page
    const creating=submit
    submit=false
    try{
      page=await request(creating?'':'/read',creating?{id,query}:{id,after},signal)
      failures=0
    }catch(e){
      if(signal.aborted || (e instanceof JobError && e.status<500) || ++failures>3) throw e
      status('连接中断，正在读取原任务 · '+failures+'/3')
      await delay(500*2**(failures-1),signal)
      continue
    }
    if(!Array.isArray(page.events)||page.next!==after+page.events.length) throw Error('任务游标异常')
    status(page.state==='queued'?'排队中':page.state==='running'?'复盘中':'')
    for(const event of page.events){
      yield event
      if(event.type==='done'||event.type==='error') return
    }
    if(!['queued','running'].includes(page.state)) throw Error('缺少结束事件')
    after=page.next
    await delay(750,signal)
  }
}
