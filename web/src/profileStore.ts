import {onScopeDispose,ref,shallowRef} from 'vue'
import {mergeSamples,type Sample} from './timeline'
import {importIssue} from './focus'
import {exclusion,groups,metricNames,startPlan,track,validPlan,type Plan} from './plan'

type State={rows:Sample[];plan?:Plan;history:Plan[]}

function read([profile,active,archive]:string[]):State{
  const rows=JSON.parse(localStorage.getItem(profile)??'[]')
  const raw=localStorage.getItem(active)
  return validated({rows,plan:raw===null?undefined:JSON.parse(raw),
    history:JSON.parse(localStorage.getItem(archive)??'[]')})
}

function validated({rows,plan,history}:State):State{
  if (!Array.isArray(rows) || rows.some(r=>!r || typeof r.champion!=='string' || (r.reminder!==undefined && typeof r.reminder!=='string') ||
    (r.reminderMetric!==undefined && !Object.hasOwn(metricNames,r.reminderMetric)) ||
    (r.hasTen!==undefined && typeof r.hasTen!=='boolean') || typeof r.id!=='string' || typeof r.early!=='boolean' || !Number.isFinite(r.started) ||
    !Number.isInteger(r.multi) || !(r.gap===null || Number.isFinite(r.gap)))) throw Error()
  if ((plan!==undefined && !validPlan(plan)) || !Array.isArray(history) ||
      history.some(p=>!validPlan(p)||p.results.length!==3)) throw Error()
  return {rows,plan,history}
}

// Keep the v1 keys readable by existing installations. Revert earlier writes on quota errors.
function commit(keys:string[],before:State|undefined,next:State){
  const previous=before && [before.rows,before.plan,before.history]
  const values=[next.rows,next.plan,next.history]
  const undo:(()=>void)[]=[]
  function write(key:string,value:string|null){
    if(value===null)localStorage.removeItem(key)
    else localStorage.setItem(key,value)
  }
  try{
    values.forEach((value,i)=>{
      if(previous && value===previous[i])return
      const key=keys[i],raw=localStorage.getItem(key)
      write(key,!value || (Array.isArray(value)&&!value.length)?null:JSON.stringify(value))
      undo.push(()=>write(key,raw))
    })
  }catch(e){
    for(const restore of undo.reverse())restore()
    throw e
  }
}

// A readwrite transaction serializes callbacks on older browsers without Web Locks.
// No profile data is copied to IndexedDB.
function withTransaction(key:string,apply:()=>boolean):Promise<boolean>{
  return new Promise((resolve,reject)=>{
    const request=window.indexedDB.open('riftmind-profile-locks',1)
    request.onupgradeneeded=()=>request.result.createObjectStore('writes')
    request.onerror=()=>reject(request.error)
    request.onsuccess=()=>{
      const db=request.result
      try{
        const tx=db.transaction('writes','readwrite')
        const turn=tx.objectStore('writes').get(key)
        turn.onsuccess=()=>{
          try{resolve(apply())}catch(e){reject(e)}
        }
        tx.onabort=()=>reject(tx.error)
      }catch(e){reject(e)}
      finally{db.close()}
    }
  })
}

// History mounts a separate Profile per normalized account. Never consult a new
// account's reactive props while an old request is waiting for the lock.
export function useProfile(account:string){
  const key='rm.profile.v1.'+account,active='rm.plan.v1.'+account
  const keys=[key,active,active+'.history']
  const state=shallowRef<State>({rows:[],history:[]})
  const error=ref(false)
  let disposed=false
  function refresh(){
    try{state.value=read(keys);error.value=false}
    catch{error.value=true}
  }
  function sync(event:StorageEvent){
    if(event.key===null || keys.includes(event.key))refresh()
  }
  window.addEventListener?.('storage',sync)
  onScopeDispose(()=>{
    disposed=true
    window.removeEventListener?.('storage',sync)
  })
  async function change(update?:(latest:State)=>State|undefined){
    function apply(){
      if(disposed)return false
      // Explicit clearing must work even when a stored record is corrupted.
      if(!update){
        const empty={rows:[],history:[]}
        commit(keys,undefined,empty)
        state.value=empty
        error.value=false
        return true
      }
      const latest=read(keys)
      const next=update(latest)
      if(next)commit(keys,latest,next)
      state.value=next??latest
      error.value=false
      return !!next
    }
    try{
      const locks=window.navigator?.locks
      if(locks)return await locks.request(key,apply)
      if(window.indexedDB)return await withTransaction(key,apply)
      return apply()
    }catch{error.value=true;return false}
  }
  refresh()
  // Recover samples saved by older versions between the profile and plan writes.
  function reconcile({rows,plan}:State){
    if(plan)for(const row of [...rows].reverse())plan=track(plan,row)
    return plan
  }
  if(reconcile(state.value)!==state.value.plan)
    void change(s=>({...s,plan:reconcile(s)}))

  async function add(sample:Sample,importing=false){
    let message=''
    const saved=await change(s=>{
      if(importing){
        message=importIssue(sample,s.rows,Date.now())
        if(message)return
      }
      const rows=mergeSamples(s.rows,sample)
      if(!rows.some(r=>r.id===sample.id))return
      const plan=s.plan && track(s.plan,sample)
      message='已加入画像'+(s.plan?' · '+(plan===s.plan?exclusion(s.plan,sample):'计入本轮'):'')
      return {...s,rows,plan}
    })
    return {saved,message:error.value?'本机保存失败':message||'未加入画像'}
  }
  function start(request:Plan){
    return change(s=>{
      if(s.plan)return
      const rows=s.rows.filter(r=>!request.queue || r.queue===request.queue)
      const group=groups(rows,request.champion).find(g=>g.role===request.role)
      const plan=group && startPlan(group,request.metric,request.queue??0,Date.now())
      if(plan)return {...s,plan:{...plan,recommendation:request.recommendation}}
    })
  }
  function end(expected:Plan,feedback?:{attempts:number;executed:number;capturedAt:number}){
    return change(s=>{
      const p=s.plan
      if(!p || JSON.stringify(p)!==JSON.stringify(expected))return
      const archived=p.results.length===3 && feedback && p.recommendation
        ? {...p,recommendation:{...p.recommendation,feedback}} : p
      const history=p.results.length===3?[archived,...s.history.filter(h=>h.start!==p.start)].slice(0,50):s.history
      return {...s,history,plan:undefined}
    })
  }
  function updateActions(expected:Plan,checked:string[]){
    return change(s=>{
      const p=s.plan
      if(!p || JSON.stringify(p)!==JSON.stringify(expected))return
      return {...s,plan:{...p,checkedActions:checked}}
    })
  }
  function dismiss(id:string){
    return change(s=>({...s,rows:s.rows.map(r=>r.id===id?{...r,reminder:undefined,reminderMetric:undefined}:r)}))
  }
  function clear(){
    return change()
  }
  const backupStatus=ref('')
  const backingUp=ref(false)
  async function backup(operation:'save'|'restore'|'delete'){
    if(disposed || backingUp.value)return
    backingUp.value=true
    backupStatus.value=''
    async function request(op:string,expected?:string,payload?:string){
      const response=await fetch('/api/v1/training/backup',{
        method:'POST',headers:{'Content-Type':'application/json','X-RiftMind-Training':'1'},
        body:JSON.stringify({operation:op,account,expected,payload}),signal:AbortSignal.timeout(10000)
      })
      if(response.status===409)throw Error('conflict')
      if(!response.ok)throw Error()
      const result=await response.json()
      if(typeof result.version!=='string')throw Error()
      return result
    }
    try{
      const saved=await request('read')
      if(disposed)return
      if(operation==='restore'){
        if(!saved.payload){backupStatus.value='此账号暂无备份';return}
        const restored=validated(JSON.parse(saved.payload))
        const ok=await change(s=>s.rows.length || s.plan || s.history.length ? undefined : restored)
        backupStatus.value=ok?'已恢复训练画像':error.value?'本机写入失败':'为避免覆盖，只能恢复到空画像'
        return
      }
      if(operation==='delete'){
        if(!saved.payload){backupStatus.value='此账号暂无备份';return}
        if(!confirm('删除 '+account+' 的本机服务备份？浏览器数据会保留。'))return
        await request('delete',saved.version)
        backupStatus.value='已删除备份'
        return
      }
      const latest=read(keys)
      if(!latest.rows.length && !latest.history.length && !latest.plan){backupStatus.value='暂无可备份的训练记录';return}
      const payload=JSON.stringify(latest)
      if(saved.payload===payload){backupStatus.value='备份与当前画像一致';return}
      if(saved.payload){
        const old=validated(JSON.parse(saved.payload))
        if(!confirm('覆盖 '+account+' 的已有备份（'+old.rows.length+' 场、'+old.history.length+' 轮）？'))return
      }
      await request('save',saved.version,payload)
      backupStatus.value='已备份 '+latest.rows.length+' 场、'+latest.history.length+' 轮'
    }catch(e){
      backupStatus.value=e instanceof Error && e.message==='conflict'?'备份已被其他页面修改，请重新核对':'操作失败，请检查本机服务与备份数据'
    }finally{backingUp.value=false}
  }
  return {backup,backupStatus,backingUp,state,error,add,start,end,updateActions,dismiss,clear,refresh}
}
