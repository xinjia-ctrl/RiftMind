import {versionPair,differences,impact} from './patch.js'
const $=id=>document.getElementById(id)
const tabs=['建议 Ban','反选','出装与打法','对线攻略']
let data,id,original,draft,tab=0,busy=false,board,cloud=false,originNote=''
const workflow='/api/editor/workflow'
const heroName=key=>data.heroes.find(h=>h.id===key)?.name??key
const coverage=key=>board.coverage.find(h=>h.hero===key)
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
  $('queue').disabled=busy
  $('save').disabled=busy
  $('save').textContent=dirty()?'检查并送审':'提交版本复核'
  $('reset').disabled=busy||!dirty()
  $('msg').textContent=message??(dirty()?'有未保存的修改':'')
}
function list(){
  $('list').replaceChildren()
  const q=$('query').value.trim().toLowerCase()
  for(const h of data.heroes){
    if(![h.name,h.title,h.id,...h.aliases].some(s=>s.toLowerCase().includes(q)))continue
    const info=coverage(h.id),filter=$('filter').value
    if(!info || (filter==='missing'&&info.matches) || (filter==='ban'&&info.bans>=3)
      || (filter==='pick'&&info.picks>=3) || (filter==='stale'&&info.verified)
      || (filter==='issues'&&!info.gaps.length)) continue
    const b=button($('list'),h.name,()=>openHero(h.id),id===h.id)
    el(b,'small',info.matches+' 对线 · '+info.bans+' 禁用')
  }
  if(!$('list').childElementCount)el($('list'),'small','没有匹配的英雄')
}
function openHero(next){
  if(busy||id===next||dirty()&&!confirm('放弃未保存的修改并切换英雄？'))return
  id=next
  originNote=''
  const score=coverage(id)
  $('auditTitle').textContent=(score.verified?'本版本已复核':'本版本待复核')+' · '+score.matches+' 对线 / '+score.bans+' 禁用 / '+score.picks+' 反选 · '+score.gaps.length+' 条提示'
  $('gaps').replaceChildren()
  for(const gap of score.gaps) el($('gaps'),'div',gap)
  el($('gaps'),'small','提示基于正式库。覆盖数和结构检查不能证明战术有效，请结合版本与对局复核。')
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
$('filter').onchange=()=>{if(board)list()}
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
      if(!existing && cloud)button(row,'DeepSeek 起草',()=>generate(item))
      if(existing && cloud && revisionFacts(item).length)
        button(row,'按差异起草修订',()=>revise(item,i))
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
$('reset').onclick=()=>{if(confirm('还原该英雄所有未保存的修改？')){originNote='';draft=structuredClone(original);render()}}
window.onbeforeunload=e=>{if(dirty()){e.preventDefault();e.returnValue=''}}
$('save').onclick=async()=>{
  for(const node of $('form').querySelectorAll('input,textarea,select'))if(!node.reportValidity())return
  if(busy)return
  review(false)
}
async function api(suffix='',payload,ai=false){
  const r=await fetch(workflow+suffix,{cache:'no-store',...(payload?{
    method:'POST',headers:{'Content-Type':'application/json','X-RiftMind-Edit':'1',...(ai?{'X-RiftMind-Cloud':'1'}:{})},
    body:JSON.stringify(payload)}:{})})
  if(!r.ok)throw Error(({400:'检查空白字段、重复英雄、重复阶段或版本说明。',409:'正式内容、审核状态或版本已变更。请保留你的修改后刷新核对。',502:'云端未给出可用的四阶段攻略，草稿未修改。'})[r.status]||'操作未完成，请刷新审核队列核对状态。')
  return r.json()
}
async function generate(item){
  if(busy||!confirm('将双方打法和反向攻略发给 DeepSeek，按用量计费。将覆盖本条尚未送审的标题和阶段内容，是否继续？'))return
  busy=true
  status('正在起草…')
  let message
  try{
    const generated=await api('/generate',{ally:id,enemy:item.enemy},true)
    Object.assign(item,generated)
    originNote='DeepSeek 辅助起草 · '+heroName(id)+'对'+heroName(item.enemy)
    message='已填入草稿。请核对技能、版本与应对时机，再提交审核。'
  }catch(e){message=e.message}
  finally{busy=false;render();status(message)}
}
async function submit(version,source){
  if(busy||!source.trim())return
  $('review').close()
  busy=true
  status('正在送审…')
  let message
  try{
    const row=await api('',{hero:id,patch:board.patch,source,change:{original,draft},restore:version})
    board.queue.unshift(row.ticket)
    draft=structuredClone(original)
    originNote=''
    stats()
    message='已送审，正式攻略未变。点击「审核队列」查看。'
  }catch(e){message=e.message}
  finally{busy=false;render();status(message)}
}
function stats(){
  const rows=board.coverage
  $('stats').replaceChildren()
  el($('stats'),'b','攻略版本 '+board.patch)
  el($('stats'),'div',rows.filter(x=>x.matches).length+' / '+rows.length+' 位有对线攻略')
  el($('stats'),'div',rows.filter(x=>x.bans<3).length+' 位禁用不足三条')
  el($('stats'),'div',rows.filter(x=>x.verified).length+' 位已复核')
  $('queue').textContent='审核队列 · '+board.queue.length+' 待审'
}
async function load(){
  const r=await fetch('/api/v1/catalog',{cache:'no-store'})
  if(!r.ok)throw Error()
  const catalog=await r.json()
  const writable=r.headers.get('X-RiftMind-Source')==='mysql'
  const patch=r.headers.get('X-RiftMind-Patch')
  if(!writable){
    data=catalog
    document.body.classList.add('readonly')
    $('name').textContent='攻略版本复核'
    $('source').textContent='只读快照'
    initPatch(patch,false)
    return
  }
  board=await api()
  cloud=await fetch('/api/v1/capabilities').then(r=>r.json()).then(x=>x.deepseek).catch(()=>false)
  data=catalog
  $('source').textContent='MySQL · '+data.heroes.length+' 位英雄'
  stats()
  initPatch(board.patch,true)
  const requested=new URLSearchParams(location.search).get('hero')
  openHero(data.heroes.find(h=>h.id===requested)?.id??'DrMundo')
}
load().catch(()=>{$('name').textContent='请用 start.command 启动 MySQL 模式后打开攻略编辑。'})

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

function compare(page,version=0,entry=null){
  const a=fields(entry?entry.change.original:original),b=fields(page)
  const box=$('diff')
  box.replaceChildren()
  const changed=[...new Set([...a.keys(),...b.keys()])].filter(k=>a.get(k)!==b.get(k))
  for(const k of changed){
    const item=el(box,'article')
    el(item,'b',k)
    el(item,'p',(entry?'送审前　':'当前　')+(a.get(k)??'未收录'))
    el(item,'p',(version?'恢复后　':'发布后　')+(b.get(k)??'移除此项'))
  }
  if(!changed.length)el(box,'p','正文未变，请逐项复核当前版本。')
  if(entry||!changed.length){
    const full=el(box,'details')
    full.open=!changed.length
    el(full,'summary','本次送审的完整攻略')
    for(const [key,value] of b){
      el(full,'b',key)
      el(full,'p',value)
    }
  }
  const blocked=version&&dirty()
  $('summary').textContent=blocked?'有未送审的草稿，请先送审或还原。':'共 '+changed.length+' 项变化'
  if(entry){$('apply').hidden=true;box.scrollTop=0;return}
  const source=el(box,'label','资料来源或复核依据 · '+board.patch)
  const input=el(source,'textarea')
  input.placeholder='记录对局、补丁说明或个人测试依据，方便审核时核对'
  input.maxLength=500
  input.value=version?'恢复历史第 '+version+' 版':originNote
  $('apply').textContent=version?'送审恢复第 '+version+' 版':'提交审核'
  input.oninput=()=>{$('apply').disabled=!!blocked||!input.value.trim()||!!(version&&!changed.length)}
  input.oninput()
  $('apply').onclick=()=>submit(version,input.value)
  box.scrollTop=0
}

let requestId=0
$('close').onclick=()=>$('review').close()
$('history').onclick=()=>review(true)
function review(history){
  const ticket=++requestId
  $('heading').textContent=$('name').textContent.split(' · ')[0]+(history?'的修改历史':'的送审预览')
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

$('dismiss').onclick=()=>$('inbox').close()
$('queue').onclick=async()=>{
  if(busy||dirty())return status('请先送审或还原当前草稿。')
  $('tickets').textContent='正在读取…'
  $('inbox').showModal()
  try{
    board=await api()
    stats()
    const box=$('tickets')
    box.replaceChildren()
    for(const [title,rows] of [['待审核',board.queue],['最近处理的 40 条',board.recent]]){
      el(box,'b',title)
      if(!rows.length)el(box,'p','暂无记录')
      for(const row of rows){
        const card=el(box,'article')
        const state={PENDING:'待审核',PUBLISHED:'已通过',RETURNED:'已退回'}[row.state]
        const heading=el(card,'div')
        heading.className='row'
        el(heading,'strong',heroName(row.hero)+' · '+state)
        button(heading,'查看详情',()=>inspect(row.key))
        el(card,'small',row.patch+' · '+new Date(row.submitted).toLocaleString('zh-CN')+' · 基线 '+row.base+
          (row.revision?' → '+row.revision:''))
        el(card,'p',row.source)
        if(row.note)el(card,'p','审核意见 · '+row.note)
      }
    }
  }catch(e){$('tickets').textContent=e.message}
}
async function inspect(key){
  const ticket=++requestId
  try{
    const entry=await api('/'+key)
    if(ticket!==requestId||!$('inbox').open)return
    const row=entry.ticket
    $('inbox').close()
    $('heading').textContent=heroName(row.hero)+' · '+row.patch+' · 审核详情'
    const info=$('versions')
    info.replaceChildren()
    el(info,'p','提交依据 · '+row.source)
    if(row.restore)el(info,'b','将恢复历史第 '+row.restore+' 版，可能移除后续添加的对局。')
    if(row.note)el(info,'p','审核意见 · '+row.note)
    compare(entry.change.draft,row.restore,entry)
    const diff=$('diff')
    if(entry.checks.length)el(diff,'p','质量提示 · '+entry.checks.join(' / '))
    const bottom=$('summary')
    if(row.state==='PENDING'){
      const input=el(el(diff,'label','审核意见（必填）'),'textarea')
      input.maxLength=500
      input.placeholder='核对来源、英雄视角、技能和版本后，记录通过或退回原因'
      const decide=async approve=>{
        if(!input.value.trim()){input.focus();return}
        if(approve&&!confirm('确认已复核本条内容并更新正式攻略？'))return
        yes.disabled=no.disabled=$('close').disabled=true
        $('review').oncancel=e=>e.preventDefault()
        try{
          await api('/'+key+'/decision',{approve,note:input.value})
          window.history.replaceState(null,'','/admin.html?hero='+encodeURIComponent(row.hero))
          location.reload()
        }catch(e){
          result.textContent=e.message
          no.disabled=false
          yes.disabled=row.patch!==board.patch
          $('close').disabled=false
          $('review').oncancel=null
        }
      }
      const result=el(bottom,'span')
      const no=button(bottom,'退回修改',()=>decide(false))
      const yes=button(bottom,'通过并发布',()=>decide(true))
      yes.className='publish'
      if(row.patch!==board.patch){yes.disabled=true;result.textContent='版本已变化，请退回重新复核。'}
    }else if(row.state==='RETURNED'&&!row.restore){
      button(bottom,'载入退回稿',()=>{
        $('review').close()
        openHero(row.hero)
        if(JSON.stringify(original)!==JSON.stringify(entry.change.original))
          return status('正式稿已变化，请根据审核详情重新编辑，避免覆盖新内容。')
        draft=structuredClone(entry.change.draft)
        originNote=row.source
        render()
        status(row.note)
      })
    }
    $('review').showModal()
  }catch(e){$('tickets').textContent=e.message}
}

let comparison
function revisionFacts(item){
  if(!comparison || comparison.to!==board.patch)return []
  return comparison.changes.filter(c=>c.kind==='champion' && [id,item.enemy].includes(c.id)
    || c.kind==='item' && original.build?.items.includes(Number(c.id)))
    .flatMap(c=>c.lines.map(line=>c.id+' · '+line)).slice(0,16)
}
async function revise(item,index){
  const evidence=revisionFacts(item)
  if(busy || !evidence.length)return
  if(!confirm('将正式对线、双方打法、反向参考及以下差异发送给 DeepSeek，按用量计费。成功后覆盖这一条的未送审文字。\n'+evidence.join('\n')))return
  busy=true
  status('正在起草修订…')
  let message
  try{
    const {from,to,source}=comparison
    const next=await api('/revise',{from,to,original:original.matches[index],evidence},true)
    Object.assign(item,next)
    originNote=('DeepSeek 修订草稿 · '+from+' → '+to+' · '+source+' · '+evidence.join(' / ')).slice(0,500)
    message='修订已填入草稿，请逐条核对后送审。'
  }catch(e){message=e.message}
  finally{busy=false;render();status(message)}
}
function initPatch(patch,writable){
  $('patch').open=!writable || location.hash==='#patch'
  $('baseline').textContent='攻略基准 '+patch+(writable?' · 仅目标与基准一致时可辅助起草':' · 只读模式可复制清单，送审请启动 MySQL 模式')
  $('to').value=patch
  const [major,minor]=patch.split('.').map(Number)
  if(minor>1)$('from').value=major+'.'+(minor-1)+'.1'
  const inputs=['from','to','type','oldFile','newFile']
  function reset(){
    comparison=undefined
    $('affected').replaceChildren()
    $('notice').textContent=''
    if(writable && !busy && id)render()
  }
  for(const key of inputs)$(key).oninput=reset
  for(const method of ['online','offline']){
    $(method).disabled=false
    $(method).onclick=async()=>{
      if(busy)return
      reset()
      const from=$('from').value.trim(),to=$('to').value.trim(),kind=$('type').value
      const online=method==='online'
      if(!versionPair(from,to))return $('notice').textContent='请输入递增的三段版本号，例如 16.23.1 和 16.24.1。'
      const controls=[...inputs,'online','offline']
      for(const key of controls)$(key).disabled=true
      $('notice').textContent='正在比较…'
      try{
        const read=async(version,key)=>{
          if(!online){
            const file=$(key).files[0]
            if(!file || file.size>8000000)throw Error('请选择两个不超过 8 MB 的同类文件。')
            return JSON.parse(await file.text())
          }
          const url='https://ddragon.leagueoflegends.com/cdn/'+version+'/data/zh_CN/'+kind+'.json'
          const r=await fetch(url,{credentials:'omit',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(90000)})
          if(!r.ok)throw Error()
          return r.json()
        }
        const [before,after]=await Promise.all([read(from,'oldFile'),read(to,'newFile')])
        const changes=differences(before,after,kind,from,to)
        const pages=impact(data,changes)
        const source=online?'Riot Data Dragon':'本机文件（来源待核实）'
        comparison={from,to,changes,source}
        $('notice').textContent=from+' → '+to+' · '+changes.length+' 个对象变化 · '+pages.length+' 页需复核'+
          (to===patch?'':' · 目标与攻略基准不同，仅供预览')
        const box=$('affected')
        const checklist=[source+' · '+from+' → '+to+' · '+kind,'仅包含结构化引用，待人工核实']
        const download=button(box,'导出复核清单',()=>{
          const url=URL.createObjectURL(new Blob([checklist.join('\n')],{type:'text/plain;charset=utf-8'}))
          const link=document.createElement('a')
          link.href=url
          link.download='riftmind-'+kind+'-'+from+'-'+to+'.txt'
          link.click()
          setTimeout(()=>URL.revokeObjectURL(url),1000)
        })
        download.disabled=!changes.length
        const all=el(box,'details')
        el(all,'summary','全部结构化差异（含未引用对象）')
        for(const c of changes){
          const line=c.id+' · '+c.lines.join(' / ')
          el(all,'p',line)
          checklist.push(line)
        }
        for(const page of pages){
          const card=el(box,'article')
          el(card,'b',heroName(page.hero)+' · '+page.hero)
          const lines=page.entries.map(({section,change:c})=>{
            const label=c.kind==='champion'?heroName(c.id):data.labels[c.id]??c.id
            return section+' · '+label+'（'+c.id+'） · '+c.lines.join(' / ')
          })
          checklist.push('', '[ ] '+heroName(page.hero)+' · '+page.hero,...lines)
          el(card,'pre',lines.join('\n'))
          if(writable)button(card,'打开攻略',()=>{
            if(busy)return
            openHero(page.hero)
            if(id!==page.hero)return
            tab=page.entries.some(e=>e.change.kind==='item')?2:3
            render()
            $('tabs').scrollIntoView({block:'start'})
          })
        }
        if(writable && !busy)render()
      }catch(e){
        $('notice').textContent=e.message?.startsWith('快照')||e.message?.startsWith('请选择')?e.message:'读取失败，请检查版本和网络，或改用本机 JSON 文件。'
      }finally{for(const key of controls)$(key).disabled=false}
    }
  }
}
