import {username,personal} from './account.ts'
export type Anchor={topic:string;ordinal:number}
export type Turn={question:string;anchor:Anchor|null;title:string;facts:string[];advice:string;choices:string[];
  model?:{text:string;error:string;inputTokens:number;outputTokens:number;truncated:boolean}|null}
type Game={id:string;player:number;champion:string;mapId:number}
export type Conversation={id:string;account:string;match:string;player:number;champion:string;time:number;turns:Turn[]}
const owner=(account:string)=>account.trim().toLowerCase()
export function matchNumber(row:Conversation,account:string,games:Game[]){
  if(!row.account || row.account!==owner(account)) return 0
  return games.findIndex(g=>g.mapId===11 && g.id===row.match && g.player===row.player &&
    g.champion===row.champion && g.player>=1 && g.player<=10)+1
}

function privateRows():Conversation[]{
  return JSON.parse(personal().getItem('rm.conversations')??'[]')
}

function database():Promise<IDBDatabase>{
  return new Promise((resolve,reject)=>{
    const request=indexedDB.open('riftmind-conversations',1)
    request.onupgradeneeded=()=>{
      const store=request.result.createObjectStore('sessions',{keyPath:['account','id']})
      store.createIndex('account','account')
    }
    request.onerror=()=>reject(request.error)
    request.onsuccess=()=>resolve(request.result)
  })
}
async function transaction<T>(mode:IDBTransactionMode,action:(s:IDBObjectStore)=>IDBRequest<T>){
  const db=await database()
  try{
    return await new Promise<T>((resolve,reject)=>{
      const tx=db.transaction('sessions',mode)
      const result=action(tx.objectStore('sessions'))
      tx.oncomplete=()=>resolve(result.result)
      tx.onabort=()=>reject(tx.error)
    })
  }finally{db.close()}
}
export async function saveConversation(account:string,game:Game,turns:Turn[]){
  if(!owner(account)||!game.id||game.mapId!==11||!Number.isInteger(game.player)||game.player<1||game.player>10||!turns.length)
    throw Error('无有效场次')
  const row:Conversation={id:crypto.randomUUID(),account:owner(account),match:game.id,player:game.player,
    champion:game.champion,time:Date.now(),turns:JSON.parse(JSON.stringify(turns.slice(-6)))}
  if(username)personal().setItem('rm.conversations',JSON.stringify([row,...privateRows()]))
  else await transaction('readwrite',s=>s.add(row))
  return row
}
export async function listConversations(account:string){
  const rows:Conversation[]=username ? privateRows().filter(r=>r.account===owner(account)) : await transaction('readonly',s=>s.index('account').getAll(owner(account)))
  return rows.sort((a,b)=>b.time-a.time)
}
export function removeConversation(account:string,id:string){
  if(username){
    const rows=privateRows().filter(r=>r.account!==owner(account)||r.id!==id)
    personal().setItem('rm.conversations',JSON.stringify(rows))
    return Promise.resolve()
  }
  return transaction('readwrite',s=>s.delete([owner(account),id]))
}
