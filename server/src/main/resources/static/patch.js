// Compare only structured fields. No inference from localized prose or item names.
const pattern=/^\d{1,4}\.\d{1,4}\.\d{1,4}$/
export function versionPair(from,to) {
  if(!pattern.test(from)||!pattern.test(to))return false
  const parts=v=>v.split('.').reduce((n,v)=>n*10000+Number(v),0)
  return parts(from)<parts(to)
}
function check(ok){
  if(!ok)throw Error('快照缺失、格式错误或版本不符，请检查两个同类 Data Dragon 文件。')
}
const object=v=>v && typeof v==='object' && !Array.isArray(v)
const labels={hp:'生命值',mp:'法力或能量',movespeed:'移速',armor:'护甲',spellblock:'魔抗',attackrange:'射程',
  hpregen:'生命回复',mpregen:'资源回复',crit:'暴击',attackdamage:'攻击力',attackspeed:'攻速'}
function fieldName(key){
  const base=key.replace(/perlevel$/,'')
  return Object.hasOwn(labels,base)?(base===key?'':'成长')+labels[base]+' ('+key+')':key
}
function fields(entry,kind){
  check(object(entry.stats))
  const result=new Map()
  for(const [name,value] of Object.entries(entry.stats)){
    check(/^[a-zA-Z0-9_]{1,64}$/.test(name) && Number.isFinite(value))
    result.set(name,value)
  }
  if(kind==='item'){
    check(Number.isFinite(entry.gold?.total))
    result.set('总价',entry.gold.total)
  }else check(result.size>0)
  return result
}

export function differences(before,after,kind,from,to){
  check(versionPair(from,to) && ['champion','item'].includes(kind))
  for(const snapshot of [before,after]){
    check(snapshot?.type===kind && snapshot.version=== (snapshot===before?from:to) && object(snapshot.data))
    const ids=Object.keys(snapshot.data)
    check(ids.length && ids.length<=10000 && ids.every(id=>kind==='item'?/^\d{1,8}$/.test(id):/^[A-Za-z0-9]{1,48}$/.test(id)))
  }
  const changes=[]
  for(const id of new Set([...Object.keys(before.data),...Object.keys(after.data)])){
    const a=Object.hasOwn(before.data,id)?fields(before.data[id],kind):null
    const b=Object.hasOwn(after.data,id)?fields(after.data[id],kind):null
    const lines=[]
    if(!a||!b)lines.push(a?'仅旧快照有记录':'仅新快照有记录')
    else for(const key of new Set([...a.keys(),...b.keys()])){
      if(a.get(key)!==b.get(key))lines.push(fieldName(key)+' '+(a.get(key)??'缺失')+' → '+(b.get(key)??'缺失'))
    }
    if(lines.length)changes.push({kind,id,lines})
  }
  return changes
}

export function impact(catalog,changes){
  const changed=new Map(changes.map(c=>[c.kind+'/'+c.id,c]))
  const pages=[]
  for(const h of catalog.heroes){
    const entries=[]
    const add=(type,key,section)=>{
      const change=changed.get(type+'/'+key)
      if(change)entries.push({section,change})
    }
    add('champion',h.id,'本英雄打法与对线')
    for(const item of new Set(h.build?.items))add('item',item,'推荐出装')
    for(const ban of h.bans)add('champion',ban.target,'禁用建议')
    for(const pick of h.picks)add('champion',pick.ours,'反选建议')
    for(const m of catalog.matches)if(m.ally===h.id)add('champion',m.enemy,'对线攻略')
    if(entries.length)pages.push({hero:h.id,entries})
  }
  return pages.sort((a,b)=>b.entries.length-a.entries.length)
}
