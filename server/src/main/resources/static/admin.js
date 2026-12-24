'use strict'
const $=id=>document.getElementById(id)
const tabs=['建议 Ban','反选','出装与打法','对线攻略']
let data,id,original,draft,tab=0,busy=false
function el(parent,type,text){
  const node=document.createElement(type)
  if(text!=null)node.textContent=text
  parent.append(node)
  return node
}
function button(parent,title,action,active=false){
  const b=el(parent,'button',title)
  b.onclick=action
  if(active)b.className='active'
  return b
}
function dirty(){return JSON.stringify(original)!==JSON.stringify(draft)}
function status(message){
  $('form').disabled=busy
  $('history').disabled=busy
  $('save').disabled=$('reset').disabled=busy||!dirty()
  $('msg').textContent=message??(dirty()?'有未保存的修改':'')
}
function list(){
  $('list').replaceChildren()
  const q=$('query').value.trim().toLowerCase()
  for(const h of data.heroes){
    if(![h.name,h.title,h.id,...h.aliases].some(s=>s.toLowerCase().includes(q)))continue
    const b=button($('list'),h.name,()=>openHero(h.id),id===h.id)
    el(b,'small',h.title)
  }
  if(!$('list').childElementCount)el($('list'),'small','没有匹配的英雄')
}
function openHero(next){
  if(busy||id===next||dirty()&&!confirm('放弃未保存的修改并切换英雄？'))return
  id=next
  $('view').href='/?hero='+encodeURIComponent(id)
  const h=data.heroes.find(x=>x.id===id)
  $('name').textContent=h.name+' · '+h.title
  const {guide,build,bans,picks}=h
  original={guide,build,bans,picks,matches:data.matches.filter(m=>m.ally===id)}
  draft=structuredClone(original)
  list()
  render()
}
function field(parent,label,obj,key,options=null,single=false){
  const wrap=el(parent,'label',label)
  const node=el(wrap,options?'select':single?'input':'textarea')
  if(options)for(const [value,name] of options)node.add(new Option(name,value))
  node.value=obj[key]
  node.required=true
  if(!options)node.maxLength=single?255:1500
  node.oninput=()=>{
    obj[key]=typeof obj[key]==='number'?Number(node.value):node.value
    status()
  }
  return node
}
function render(){
  $('tabs').replaceChildren()
  tabs.forEach((title,i)=>button($('tabs'),title,()=>{if(!busy){tab=i;render()}},tab===i))
  const form=$('form')
  form.replaceChildren()
  status()
  if(tab===2)return buildForm(form)
  const rows=[draft.bans,draft.picks,null,draft.matches][tab]
  const key=['target','ours','','enemy'][tab]
  const options=data.heroes.filter(h=>h.id!==id).map(h=>[h.id,h.name+' · '+h.title])
  if(!rows.length)el(form,'p','还没有这个英雄的对线攻略。')
  rows.forEach((item,i)=>{
    const card=el(form,'article')
    const row=el(card,'div',tabs[tab]+'  /  '+(i+1))
    row.className='row'
    const existing=tab===3&&i<original.matches.length
    if(!existing&&(tab===3||rows.length>1))
      button(row,'移除此条',()=>{if(confirm('从草稿中移除此条？')){rows.splice(i,1);render()}})
    field(card,tab===1?'我方选择':'对方英雄',item,key,options).disabled=existing
    if(tab===3){
      field(card,'攻略标题',item,'title',null,true)
      ;['开局','三级后','六级后','撤退信号'].forEach((label,j)=>field(card,label,item.steps,j))
    }else{
      field(card,tab===0?'禁用理由':'对线计划',item,tab===0?'why':'plan')
      field(card,tab===0?'没禁到怎么打':'注意事项',item,tab===0?'reply':'risk')
    }
  })
  button(form,'＋ 添加'+tabs[tab],()=>{
    const next=options.find(([v])=>!rows.some(x=>x[key]===v))
    if(!next)return status('已包含所有对手')
    rows.push(tab===3?{ally:id,enemy:next[0],title:'',steps:['','','','']}:
      tab===0?{target:next[0],why:'',reply:''}:{ours:next[0],plan:'',risk:''})
    render()
    form.lastElementChild.previousElementSibling.scrollIntoView({block:'start'})
  })
}
function buildForm(form){
  const b=draft.build
  if(!b){
    el(form,'p','尚未收录详细打法。可从已有英雄复制一份出装作为编辑起点。')
    const template={id:data.heroes.find(h=>h.build).id}
    field(form,'参考英雄',template,'id',data.heroes.filter(h=>h.build).map(h=>[h.id,h.name]))
    button(form,'＋ 创建出装和打法',()=>{
      draft.build=structuredClone(data.heroes.find(h=>h.id===template.id).build)
      draft.guide=Array(6).fill('')
      render()
    })
    return
  }
  const card=el(form,'article','装备与符文')
  const grid=el(card,'div')
  grid.className='grid'
  const items=Object.entries(data.labels).filter(([n])=>Number(n)<8000 || n==='8020')
  b.items.forEach((_,i)=>field(grid,i?'第 '+i+' 件':'出门装',b.items,i,items))
  field(grid,'基石符文',b,'rune',null,true).maxLength=80
  field(grid,'副系',b,'secondary',null,true).maxLength=80
  field(card,'出装思路',b,'gearNote')
  field(card,'符文说明',b,'runeNote')
  const levels=field(card,'1 到 18 级加点（Q W E R）',{value:b.levels.join(' ')},'value',null,true)
  levels.oninput=()=>{
    b.levels=levels.value.toUpperCase().replace(/\s/g,'').split('')
    levels.setCustomValidity(/^[QWER]{18}$/.test(b.levels.join(''))?'':'请填入 18 个技能键')
    status()
  }
  const guide=el(form,'article','实战打法')
  ;['标题','对线思路','连招','连招说明','团战思路','常见失误'].forEach((l,i)=>field(guide,l,draft.guide,i,null,i===0))
}
$('query').oninput=()=>{if(data)list()}
$('reset').onclick=()=>{if(confirm('还原该英雄所有未保存的修改？')){draft=structuredClone(original);render()}}
window.onbeforeunload=e=>{if(dirty()){e.preventDefault();e.returnValue=''}}
$('save').onclick=async()=>{
  for(const node of $('form').querySelectorAll('input,textarea,select'))if(!node.reportValidity())return
  if(!dirty()||busy)return
  review(false)
}
async function submit(version){
  if(busy)return
  $('review').close()
  busy=true
  status('正在保存…')
  let message
  try{
    const r=await fetch('/api/editor/'+id+(version?'?restore='+version:''),{method:'PUT',headers:{'Content-Type':'application/json','X-RiftMind-Edit':'1'},body:JSON.stringify({original,draft})})
    if(!r.ok){
      message=r.status===409?'内容已变化，请备份草稿并刷新。':r.status===400?'请检查各页空白字段、重复对手和技能加点。':'未保存，请检查服务。'
      return
    }
    original=await r.json()
    const {matches,...hero}=original
    Object.assign(data.heroes.find(h=>h.id===id),hero)
    data.matches=data.matches.filter(m=>m.ally!==id).concat(matches)
    draft=structuredClone(original)
    message=version?'已恢复第 '+version+' 版，刷新图鉴即可查看。':'已保存，刷新图鉴即可查看。'
  }catch{message='连接中断，请核对图鉴后再试。'}
  finally{busy=false;render();status(message)}
}
async function load(){
  const r=await fetch('/api/v1/catalog',{cache:'no-store'})
  if(!r.ok||r.headers.get('X-RiftMind-Source')!=='mysql')throw Error()
  data=await r.json()
  $('source').textContent='MySQL · '+data.heroes.length+' 位英雄'
  const requested=new URLSearchParams(location.search).get('hero')
  openHero(data.heroes.find(h=>h.id===requested)?.id??'DrMundo')
}
load().catch(()=>{$('name').textContent='无法加载数据库，请检查服务。'})

function fields(page){
  const result=new Map()
  const name=key=>data.heroes.find(h=>h.id===key)?.name??key
  const put=(group,label,value)=>result.set(group+' · '+label,value)
  page.bans.forEach((b,i)=>{
    put('禁用 '+(i+1),'英雄',name(b.target))
    put('禁用 '+(i+1),'理由',b.why)
    put('禁用 '+(i+1),'应对',b.reply)
  })
  page.picks.forEach((p,i)=>{
    put('反选 '+(i+1),'英雄',name(p.ours))
    put('反选 '+(i+1),'计划',p.plan)
    put('反选 '+(i+1),'风险',p.risk)
  })
  page.guide.forEach((s,i)=>put('打法',['标题','对线','连招','连招说明','团战','常见失误'][i],s))
  const b=page.build
  if(b){
    put('出装','装备',b.items.map(n=>data.labels[n]??n).join(' → '))
    put('出装','加点',b.levels.join(' '))
    put('出装','符文',b.rune+' / '+b.secondary)
    put('出装','思路',b.gearNote)
    put('出装','符文说明',b.runeNote)
  }
  page.matches.forEach(m=>{
    const group='对阵'+name(m.enemy)
    put(group,'标题',m.title)
    m.steps.forEach((s,i)=>put(group,['开局','三级后','六级后','撤退信号'][i],s))
  })
  return result
}

function compare(page,version=0){
  const a=fields(original),b=fields(page)
  const box=$('diff')
  box.replaceChildren()
  const changed=[...new Set([...a.keys(),...b.keys()])].filter(k=>a.get(k)!==b.get(k))
  for(const k of changed){
    const item=el(box,'article')
    el(item,'b',k)
    el(item,'p','当前　'+(a.get(k)??'未收录'))
    el(item,'p',(version?'恢复后　':'保存后　')+(b.get(k)??'移除此项'))
  }
  if(!changed.length)el(box,'p','与当前已保存的内容相同。')
  const blocked=version&&dirty()
  $('summary').textContent=blocked?'有未保存的草稿，请先保存或还原。':'共 '+changed.length+' 项变化'
  $('apply').textContent=version?'恢复第 '+version+' 版':'确认保存'
  $('apply').disabled=!changed.length||!!blocked
  $('apply').onclick=()=>{
    if(version&&!confirm('将该英雄恢复到第 '+version+' 版？当前内容会保留在历史中。'))return
    submit(version)
  }
  box.scrollTop=0
}

let requestId=0
$('close').onclick=()=>$('review').close()
$('history').onclick=()=>review(true)
function review(history){
  const ticket=++requestId
  $('heading').textContent=$('name').textContent.split(' · ')[0]+(history?'的修改历史':'的待保存修改')
  const versions=$('versions')
  versions.replaceChildren()
  $('diff').replaceChildren()
  $('summary').textContent=''
  $('apply').disabled=true
  $('apply').hidden=history
  $('review').showModal()
  if(!history)return compare(draft)
  async function loadPage(before){
    $("apply").hidden=true; $("diff").replaceChildren(); $("summary").textContent=""
    versions.textContent='正在读取…'
    try{
      const r=await fetch('/api/editor/'+id+'/history'+(before?'?before='+before:''),{cache:'no-store'})
      if(!r.ok)throw Error()
      const rows=await r.json()
      if(ticket!==requestId)return
      versions.replaceChildren()
      if(!rows.length){
        $('diff').textContent=before?'已到最早记录。':'还没有修改记录。第一次保存时会同时保留原稿和新版。'
        if(before)button(versions,'返回最新',()=>loadPage())
        return
      }
      const items=rows.map(row=>[row.version,'第 '+row.version+' 版　'+new Date(row.savedAt).toLocaleString('zh-CN',{hour12:false})+
        (row.restoredFrom?'　恢复自第 '+row.restoredFrom+' 版':row.version===1?'　原稿':'')])
      const chosen={v:JSON.stringify(original)===JSON.stringify(rows[0].page)&&rows.length>1?rows[1].version:rows[0].version}
      const select=field(versions,'与当前已保存版本对比',chosen,'v',items)
      const show=()=>{
        const row=rows.find(x=>x.version===Number(select.value))
        $('apply').hidden=false
        compare(row.page,row.version)
      }
      select.oninput=show
      show()
      if(before)button(versions,'返回最新',()=>loadPage())
      if(rows.length===20)button(versions,'更早记录',()=>loadPage(rows.at(-1).version))
    }catch{
      if(ticket===requestId)versions.textContent='读取历史失败，请关闭后重试。'
    }
  }
  loadPage()
}
