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

export async function withStorageLock(key:string,apply:()=>boolean):Promise<boolean>{
  const locks=window.navigator?.locks
  if(locks)return locks.request(key,apply)
  if(window.indexedDB)return withTransaction(key,apply)
  // Last resort: synchronous read/modify/write, without cross-process exclusion.
  return apply()
}
