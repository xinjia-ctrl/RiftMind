import {personal} from './account.ts'
import {onScopeDispose,ref} from 'vue'

type Snapshot={version:string;payload?:string|null}

export function useProfileSync(account:string, snapshot:()=>string|undefined) {
  const key='rm.training-sync.v1.'+account
  const enabled=ref(false)
  const busy=ref(false)
  const status=ref('')
  let disposed=false
  let pending=false
  let failures=0
  let timer:ReturnType<typeof setTimeout>|undefined
  const controller=new AbortController()

  async function request(operation:string,expected?:string,payload?:string):Promise<Snapshot>{
    const response=await fetch('/api/v1/training/backup',{
      method:'POST',headers:{'Content-Type':'application/json','X-RiftMind-Training':'1'},
      body:JSON.stringify({operation,account,expected,payload}),
      signal:AbortSignal.any([controller.signal,AbortSignal.timeout(10000)])
    })
    if(response.status===409)throw Error('conflict')
    if(response.status>=400 && response.status<500)throw Error('invalid')
    if(!response.ok)throw Error()
    const result=await response.json()
    if(typeof result.version!=='string' || !result.version)throw Error('invalid')
    return result
  }

  function localSnapshot(){
    try{return snapshot()}catch{throw Error('invalid')}
  }

  function schedule(delay=350){
    if(disposed || !enabled.value)return
    clearTimeout(timer)
    pending=true
    if(!busy.value)timer=setTimeout(flush,delay)
  }

  function stop(message='已关闭自动保存，服务备份保留'){
    clearTimeout(timer)
    pending=false
    enabled.value=false
    status.value=message
    try{personal().removeItem(key)}catch{status.value='无法更新本机设置，请检查浏览器存储'}
  }

  async function flush(){
    if(disposed || !enabled.value || busy.value)return
    pending=false
    busy.value=true
    let expected:string|null=null
    let delay=350
    try{
      // Never advance a stale client's version by reading the remote head.
      expected=personal().getItem(key)
      if(!expected){enabled.value=false;return}
      const payload=localSnapshot()
      if(!payload){status.value='画像为空，保留服务备份';return}
      const saved=await request('save',expected,payload)
      if(disposed || !enabled.value)return
      if(personal().getItem(key)!==expected){pending=true;return}
      personal().setItem(key,saved.version)
      failures=0
      status.value='已自动保存到本机服务'
      if(localSnapshot()!==payload)pending=true
    }catch(e){
      if(disposed || !enabled.value)return
      if(e instanceof Error && e.message==='conflict'){
        if(personal().getItem(key)!==expected)pending=true
        else stop('版本冲突，已停止自动保存。请核对本机与服务记录。')
      }else if(e instanceof Error && e.message==='invalid'){
        stop('服务拒绝写入，已停止自动保存。请检查数据和访问地址。')
      }else{
        delay=Math.min(60000,2000*2**Math.min(failures++,5))
        status.value='本地进度已保留，'+delay/1000+' 秒后重试'
        pending=true
      }
    }finally{
      busy.value=false
      if(pending)schedule(delay)
    }
  }

  async function enable(){
    if(disposed || busy.value)return
    busy.value=true
    try{
      const remote=await request('read')
      if(disposed)return
      const local=localSnapshot()
      if(remote.payload && remote.payload!==local){
        status.value='已有不同的服务备份，请先恢复或手动核对后备份'
        return
      }
      personal().setItem(key,remote.version)
      enabled.value=true
      failures=0
      status.value='自动保存已开启'
    }catch{status.value='暂时无法开启，请检查服务与本机存储'}
    finally{busy.value=false}
    schedule(0)
  }

  function resume(){
    try{enabled.value=!!personal().getItem(key)}
    catch{enabled.value=false}
    if(enabled.value)schedule()
    else {
      clearTimeout(timer)
      status.value=''
    }
  }
  function storage(event:StorageEvent){
    if(event.key===key || event.key===null)resume() // Other tabs can disable or resume this account.
  }
  const online=()=>schedule(0)
  window.addEventListener?.('storage',storage)
  window.addEventListener?.('online',online)
  onScopeDispose(()=>{
    disposed=true
    clearTimeout(timer)
    controller.abort()
    window.removeEventListener?.('storage',storage)
    window.removeEventListener?.('online',online)
  })
  resume()
  return {enabled,busy,status,request,schedule,enable,stop}
}
