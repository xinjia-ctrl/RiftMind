import { ref } from 'vue'

// Only the authenticated HTML response includes this snapshot. Never fall back to
// guest data when it is present, even if the snapshot is corrupt.
type Bootstrap = {name:string;nonce:string;version:number;data:string}
const meta = typeof document === 'undefined' ? null :
  document.querySelector?.<HTMLMetaElement>('meta[name="riftmind-account"]')
const account:Bootstrap|undefined = meta
  ? JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(meta.content), c=>c.charCodeAt(0)))) : undefined
meta?.remove()
export const username = account?.name
export const saving = ref(false)
export const saveIssue = ref('')
const values = new Map<string,string>(account ? Object.entries(JSON.parse(account.data)) : [])
const temporary = new Map<string,string>()
let dirty = false
let inFlight:Promise<void>|undefined
let leaving = false

function resetPage(){
  leaving = true
  document.body.replaceChildren()
  location.replace('/')
}
const channel = account && typeof BroadcastChannel!=='undefined' ? new BroadcastChannel('rm-account') : undefined
if (account) {
  const nonce = account.nonce
  // The server also expires idle sessions. Remove private content on idle tabs.
  let idle = window.setTimeout(resetPage, 30*60*1000)
  function renew(){
    window.clearTimeout(idle)
    idle = window.setTimeout(resetPage, 30*60*1000)
  }
  if (channel) channel.onmessage = event => {
    if (event.data==='logout') resetPage()
  }
  // Apply the page binding only to this service. Never forward it to a CDN.
  const send = window.fetch.bind(window)
  window.fetch = async (input,init) => {
    const url = new URL(input instanceof Request ? input.url : input,location.href)
    if (url.origin!==location.origin) return send(input,init)
    const headers = new Headers(init?.headers ?? (input instanceof Request ? input.headers : undefined))
    headers.set('X-RiftMind-Session',nonce)
    const response = await send(input,{...init,headers,redirect:'error'})
    if (response.status===401) {
      resetPage()
      throw Error('Session expired')
    }
    if (response.ok) renew()
    return response
  }
  window.addEventListener('beforeunload',event=>{
    if (!leaving && (dirty || saving.value)) {
      event.preventDefault()
      event.returnValue = true
    }
  })
  window.addEventListener('pageshow',event=>{if(event.persisted)resetPage()})
  document.addEventListener('visibilitychange',()=>{
    if (!document.hidden) void fetch('/api/v1/capabilities').catch(()=>{})
  })
}

async function drain(){
  if (!account) return
  saving.value = true
  saveIssue.value = ''
  try {
    while (dirty) {
      const body = JSON.stringify(Object.fromEntries(values))
      const headers = {'Content-Type':'application/json','X-Revision':String(account.version)}
      dirty = false
      const res = await fetch('/account/state',{method:'POST',headers,body,signal:AbortSignal.timeout(10000)})
      if (!res.ok) {
        dirty = true
        saveIssue.value = res.status===409 ? '其他页面已更新，当前修改未保存。请复制需要的内容后刷新。' :
          res.status===413 ? '账号数据超出容量，请清理记录后重试。' : '未能保存，请重试。'
        return
      }
      account.version++
    }
  } catch {
    dirty = true
    saveIssue.value = '连接中断，修改尚未确认保存。'
  } finally { saving.value = false }
}

export function flush(){
  if (!inFlight) inFlight = Promise.resolve().then(drain).finally(()=>{inFlight=undefined})
  return inFlight
}
function changed(){
  dirty = true
  void flush()
}
function memory(map:Map<string,string>,notify:()=>void){
  return {
    getItem:(key:string)=>map.get(key)??null,
    setItem(key:string,value:string){
      if(map.get(key)!==value){map.set(key,value);notify()}
    },
    removeItem(key:string){if(map.delete(key))notify()}
  }
}
const privateStore = memory(values,changed)
const transient = memory(temporary,()=>{})
export const personal = ()=>account ? privateStore : localStorage
export const sessionData = ()=>account ? transient : sessionStorage

export async function logout(){
  await flush()
  if (dirty && !confirm('有未保存的修改，确定放弃并退出吗？')) return
  try {
    const res = await fetch('/account/logout',{method:'POST',signal:AbortSignal.timeout(8000)})
    if (!res.ok) throw Error()
    channel?.postMessage('logout')
    resetPage()
  } catch { saveIssue.value = '退出未确认，请检查服务后再次退出。' }
}
