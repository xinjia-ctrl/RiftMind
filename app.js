'use strict'
const $=id=>document.getElementById(id), panel=$('panel'), content=$('content')
const cdn='https://ddragon.leagueoflegends.com/cdn/'
const hero=id=>roster.find(h=>h.id===id)
const lanes=['全部','上路','打野','中路','下路','辅助']
const paths=['M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z','M2 21V2h19l-5 5H7v9z M11 11h10v10H11z','M12 22 3 9l6 4L6 2l6 7 6-7-3 11 6-4z','M2 17 17 2h5v5L7 22H2z M2 2h9L2 11z M22 22h-9l9-9z','M22 3v19H3l5-5h9V8z M3 3h10v10H3z','M1 5l8 3 3-6 3 6 8-3-4 7-5 1 1 7-3 2-3-2 1-7-5-1z']
let lane=0,only=false,fav=false,opened='',version='16.24.1'
let saved=new Set()
try{saved=new Set(JSON.parse(localStorage.getItem('rm.saved')||'[]'))}catch{}
const clean=s=>String(s||'').replace(/<[^>]*>/g,' ').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
const norm=s=>s.toLowerCase().replace(/[\s·'.-]/g,'')
function matches(h,q){return (!lane||h.roles.includes(String(lane)))&&(!only||guides[h.id])&&(!fav||saved.has(h.id))&&[h.name,h.title,h.id,...h.aliases].some(v=>norm(v).includes(norm(q)))}
function image(h,wide=false){
 const kind=wide?'splash':'loading'
 return `<img class="${wide?'wall':''}" alt="" ${wide?'fetchpriority="high"':'loading="lazy"'} src="${cdn}img/champion/${kind}/${h.id}_0.jpg" onerror="this.onerror=()=>this.remove();this.src='${cdn}${version}/img/champion/${h.id}.png'">`
}
// 对线目录只展示实际收录的组合。单个关键词查双方，两个关键词按我方、对方顺序查。
let directory=false, ally='', enemy=''
function searchHero(id,word){
 const h=hero(id)
 return [id,h.name,h.title,...h.aliases].some(x=>norm(x).includes(norm(word)))
}
function findPairs(query='',mine='',theirs=''){
 const words=query.trim().split(/\s*(?:对线|对阵|打|vs\.?|对|[，,\/])\s*|\s+/i).filter(Boolean)
 return matchups.filter(([a,b])=>{
  if((mine&&mine!==a)||(theirs&&theirs!==b))return false
  if(!words.length)return true
  if(words.length===1)return searchHero(a,words[0])||searchHero(b,words[0])
  return words.length===2&&searchHero(a,words[0])&&searchHero(b,words[1])
 })
}
function openDirectory(){
 if(panel.open)panel.close()
 directory=true;fav=false;ally='';enemy=''
 $('query').value=''
 list();window.scrollTo(0,0)
}
function filterSide(side,value){
 if(side===0)ally=value
 else enemy=value
 drawDirectory()
}
function swapSides(){
 const old=ally;ally=enemy;enemy=old
 drawDirectory()
}
function drawDirectory(){
 const result=findPairs($('query').value,ally,enemy)
 $('title').textContent='上路对线'
 $('count').textContent=result.length+' 篇'
 const select=(side,id,label)=>`<select aria-label="${label}" onchange="filterSide(${side},this.value)"><option value="">${label}</option>${Object.keys(guides).map(k=>`<option value="${k}" ${k===id?'selected':''}>${hero(k).name}</option>`).join('')}</select>`
 $('roles').innerHTML=`<div class="duel-filter">${select(0,ally,'我方英雄')}<button onclick="swapSides()" title="交换双方筛选" aria-label="交换双方筛选">⇄</button>${select(1,enemy,'对方英雄')}<button onclick="openDirectory()">重置</button></div>`
 const side=id=>`<span class="side">${icon(cdn+version+'/img/champion/'+id+'.png')}<b>${hero(id).name}</b></span>`
 $('cards').innerHTML=result.map(([a,b,line])=>`<button class="duel" onclick="battle('${a}','${b}')">${side(a)}<i>VS</i>${side(b)}<span class="tactic">${line}</span><span class="arrow">→</span></button>`).join('')||
 `<div class="empty">未找到这组对线攻略。试试“鳄鱼打盖伦”，或清除筛选。<br><br><button class="btn" onclick="openDirectory()">查看全部对线</button></div>`
}

function adviceHeader(id,mode){
 const h=hero(id)
 return `<div class="ban-head"><div class="perspective" role="group" aria-label="选人视角">
 ${['建议 Ban','对面选了，拿谁打？'].map((name,i)=>`<button aria-pressed="${mode===i}" onclick="switchAdvice(this,'${id}',${i})">${name}</button>`).join('')}
 </div><span>${lanes[h.roles[0]]} · ${h.name}　/　对位经验</span></div>`
}
function switchAdvice(button,id,mode){
 const box=button.closest('.ban-panel')
 box.innerHTML=mode?pickContent(id):banContent(id)
 box.querySelector('[aria-pressed="true"]').focus({preventScroll:true})
}
function pickContent(id){
 const rows=counterPicks[id]||[]
 return adviceHeader(id,1)+rows.map(({ours,plan,risk})=>{
  const h=hero(ours),match=matchups.find(([a,b])=>a===ours&&b===id)
  const guide=match?`<button onclick="battle('${ours}','${id}')">对线攻略 →</button>`:''
  return `<div class="ban-line">${icon(cdn+version+'/img/champion/'+ours+'.png')}
    <div><div class="ban-name"><strong>${h.name}</strong><small>${h.title}</small>${saved.has(ours)?'<span>★ 已收藏</span>':''}${guide}</div>
    <p>${plan}</p><div class="risk">注意：${risk}</div>
    <button class="pick-link" onclick="detail('${ours}')">查看${h.name} →</button></div></div>`
 }).join('')
}
function banPanel(id,mode=0){
 if(!banAdvice[id])return ''
 return `<section class="ban-panel">${mode?pickContent(id):banContent(id)}</section>`
}
function heroQuery(raw){
 const text=raw.trim().replace(/[？?]+$/,'')
 const q=text.replace(/^(?:对面选了|对面选|对面是|对面|怎么打|谁克制|用谁打|拿谁打|谁好打)\s*/,'').replace(/\s*(?:怎么打|拿谁打|用谁打|怕谁|被谁克制)$/,'')
 return q&&q!==text?{q,mode:1}:{q:text,mode:0}
}

function banContent(id){
 const rows=banAdvice[id]
 if(!rows)return ''
 const body=rows.map(({target,why,reply},i)=>{
  const h=hero(target)
  const short=({Aatrox:'剑魔',Fiora:'剑姬',Jax:'武器大师',DrMundo:'蒙多',Renekton:'鳄鱼',Malphite:'石头人',Darius:'诺手',Mordekaiser:'铁男',Irelia:'刀妹',Blitzcrank:'机器人',Camille:'青钢影',Kindred:'千珏'})[target]||h.name
  const link=matchups.some(([a,b])=>a===id&&b===target)
   ?`<button onclick="battle('${id}','${target}')">对线攻略 →</button>`:''
  return `<div class="ban-line">
   ${icon(cdn+version+'/img/champion/'+target+'.png')}
   <div><div class="ban-name"><span>${i?'备选':'优先禁用'}</span><strong>${short}</strong>${short===h.name?'':'<small>'+h.name+'</small>'}${link}</div>
   <p>${why}</p><details><summary>没禁到怎么打？</summary><p>${reply}</p></details></div>
  </div>`
 }).join('')
 return adviceHeader(id,0)+body
}
function singleBan(result){
 const query=heroQuery($('query').value)
 const q=norm(query.q)
 if(!q)return ''
 const found=result.length===1?result[0]:result.find(h=>[h.id,h.name,h.title,...h.aliases].some(x=>norm(x)===q))
 return found?banPanel(found.id,query.mode):''
}

function list(){
 $('query').placeholder=directory?'搜对局，如 鳄鱼打盖伦':'搜英雄，或问「谁克制蒙多」'
 $('cards').classList.toggle('duels',directory)
 document.querySelectorAll('nav button').forEach((b,i)=>b.classList.toggle('active',i===(directory?1:fav?2:0)))
 if(directory)return drawDirectory()
 const {q}=heroQuery($('query').value)
 const result=roster.filter(h=>matches(h,q))
 $('count').textContent=result.length+' 位英雄'
 $('title').textContent=fav?'我的收藏':'英雄图鉴'

 $('roles').innerHTML=lanes.map((l,i)=>`<button class="${lane===i?'active':''}" onclick="lane=${i};list()"><svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor"><path d="${paths[i]}"/></svg>${l}</button>`).join('')+`<button class="${only?'active':''}" onclick="only=!only;list()">${only?'✓ ':''}仅看详细攻略</button>`
 $('cards').innerHTML=singleBan(result)+result.map(h=>`<article class="tile"><button class="portrait" onclick="detail('${h.id}')"><span aria-hidden="true" class="mono">${h.id[0]}</span>${image(h)}<b>${h.name}</b><small>${h.title}</small></button>${star(h.id)}</article>`).join('')||`<div class="empty">${fav&&!saved.size?'还没有收藏。点击英雄卡片上的星标即可收藏。':'没有匹配的英雄，请更换关键词或筛选条件。'}<br><br><button class="btn" onclick="home()">全部英雄</button></div>`
}
function star(id){
 const yes=saved.has(id)
 return `<button class="star ${yes?'saved':''}" aria-label="${yes?'取消收藏':'收藏'}${hero(id).name}" aria-pressed="${yes}" onclick="toggle('${id}',this)">${yes?'★':'☆'}</button>`
}
function toggle(id,el){
 if(saved.has(id))saved.delete(id);else saved.add(id)
 try{localStorage.setItem('rm.saved',JSON.stringify([...saved]))}catch{$('status').textContent='收藏仅本次有效'}
 el.outerHTML=star(id)
 if(fav)list()
}
function reset(f){directory=false;fav=f;lane=0;only=false;$('query').value='';list();window.scrollTo(0,0)}
function home(){reset(false)}
function favorites(){reset(true)}
function show(html){
 content.innerHTML=html
 if(!panel.open)panel.showModal()
 panel.scrollTop=0
}
// Starting skills, max order, starting item, two core items, situational choice,
// keystone, secondary path and the reason behind each recommendation.
const builds={
 Gwen:['QEW','QEW',1056,3115,4633,3157,8010,8400,'纳什之牙方便攒层和拆塔，峡谷制造者适合持续交战。对面爆发高时用沙漏等下一轮技能。','普攻穿插针线叠征服者。副系坚决按对方的消耗或爆发选择复苏之风或骸骨镀层。'],
 DrMundo:['QEW','EQW',1054,3084,3083,3065,8437,8300,'多兰盾起手。对手允许你近身叠层时考虑心之钢，频繁被消耗时先稳住抗性。狂徒看额外生命值门槛，对面魔法伤害多时再补振奋。','能安全贴身才打不灭，别为了符文牺牲补刀。副系启迪可选行近速率，借 Q 的减速追击。'],
 Aatrox:['QEW','QEW',1055,3071,3053,6333,8010,8400,'黑切适合多段物理伤害削甲。第二件血手留出回血时间，物理伤害占比高时补死亡之舞。','多段 Q 之间穿插普攻叠征服者。坚决系可选复苏来强化回复。'],
 Sett:['EWQ','WQE',1055,6631,3053,3742,8010,8400,'能一直贴身可优先升级 Q。挺进限制对方走位，血手帮你撑到打出第二轮技能，追不上后排时补板甲。','左右拳适合持续打征服者，坚决系增加走近对手前的换血余量。'],
 Malphite:['QEW','QEW',1054,3068,3075,3110,8229,8400,'这套针对物理普攻阵容。日炎补清线，反甲针对普攻回血，冰心应对高攻速。面对法伤优先补魔抗。','Q 的减速方便彗星命中，副系坚决加强抗压。蓝量不足时优先保证能开大。'],
 Ornn:['QWE','WEQ',1054,3068,3075,3110,8437,8300,'物理上单可从日炎开始。敌方普攻回复高再考虑反甲，普攻输出多可补冰心。对线法师优先换成魔抗装。','不灭适合打出易碎后短换血。启迪系的鞋子能省经济，需要早买鞋躲技能时避免选它。'],
 Renekton:['QEW','QEW',1055,3071,3053,6333,8010,8400,'先用 Q 稳住血量。对手开始堆甲时做黑切，第二件补血手提高进场容错。物理爆发高再考虑死亡之舞。','红怒 W 能快速积累征服者层数。副系坚决让你在第二轮技能转好前更容易站住。'],
 Camille:['WEQ','QEW',1054,3078,3074,3053,8437,8000,'用 W 外圈补刀，三相配合两段 Q，贪欲补清线和续航。需要进场锁后排就补血手。','借被动护盾打不灭短换血，打完后退。精密系用来补持续作战能力。'],
 Gnar:['QWE','QWE',1055,3078,3071,3053,8021,8400,'用 Q 控距离，三相配合普攻拉扯。对面前排护甲高再出黑切，团战先手可以补血手。','迅捷步法触发后借移速拉开，坚决系提高小纳尔的换血容错。'],
 Rumble:['EQW','QEW',1054,6653,3157,3135,8229,8400,'一级对长手用 E 补刀，短手可先 Q。面具适合持续灼烧，沙漏让你开大后躲爆发。敌人开始堆魔抗再做法穿棒。','鱼叉的减速让彗星更容易命中。副系坚决适合需要贴近烤火的对局。'],
 Fiora:['QWE','QEW',1055,3074,3078,6333,8010,8400,'贪欲补清线，三相强化边线单挑。若需要频繁接物理伤害，第三件考虑死亡之舞。','连续打破绽适合征服者。副系坚决可选爆破，把对手回城的时间转化为推塔收益。'],
 Jax:['EQW','WEQ',1055,3078,3053,3110,8437,8300,'一级 E 应对普攻，靠 W 衔接三相。第二件血手方便进场，面对多名普攻英雄时考虑冰心。','不灭就绪时用 W 短换血，启迪系帮你平稳过渡到第一件成装。'],
 Darius:['WQE','QEW',1055,6631,3053,3742,8010,8400,'一级 W 适合有机会贴身的对局，摸不到就先 Q。挺进留人，血手争取叠血怒的时间，追不上时补板甲。','征服者适合拉长对拼。副系坚决按对手的消耗或爆发选择回复或减伤。'],
 Garen:['QEW','EQW',1054,6631,3046,3742,8010,8400,'挺进减速后更容易转满 E。能安全贴身再做幻影之舞，追击物理后排困难时考虑板甲。','用 E 持续叠征服者。坚决系的续航可以减少线上被迫回城的次数。'],
 Riven:['QEW','QEW',1055,3161,3071,6333,8010,8200,'青龙刀侧重多轮基础技能。对面早出护甲可以先做黑切，团战容易被物理爆发秒杀则补死亡之舞。','技能间穿插普攻叠征服者。巫术系可选超然，缩短两轮技能之间的空档。'],
 Mordekaiser:['QEW','QEW',1056,3116,6653,3157,8010,8400,'冰杖让被动更容易持续命中，面具适合打高血量目标。进场后容易被集火可以补沙漏。','靠被动维持长时间交战，选征服者。坚决系可选复苏强化护盾与回复。']
}
const labels={3115:"纳什之牙",4633:"峡谷制造者",3084:'心之钢',3083:'狂徒铠甲',3065:'振奋盔甲',3068:'日炎圣盾',3075:'荆棘之甲',1054:'多兰之盾',1055:'多兰之刃',1056:'多兰之戒',3071:'黑色切割者',3053:'斯特拉克的挑战护手',6333:'死亡之舞',3078:'三相之力',3074:'贪欲九头蛇',6653:'兰德里的折磨',3157:'中娅沙漏',3135:'虚空之杖',3110:'冰霜之心',6631:'挺进破坏者',3742:'亡者的板甲',3046:'幻影之舞',3161:'朔极之矛',3116:'瑞莱的冰晶节杖',8010:'征服者',8437:'不灭之握',8021:'迅捷步法',8229:'奥术彗星',8000:'精密',8400:'坚决',8300:'启迪',8200:'巫术'}
function sequence(start,order){
 const points=[...start], ranks={Q:1,W:1,E:1}
 for(let level=4;level<=18;level++){
  if([6,11,16].includes(level)){points.push('R');continue}
  const next=[...order].find(k=>ranks[k]<Math.min(5,Math.ceil(level/2)))
  ranks[next]++;points.push(next)
 }
 return points
}
function levelTable([start,order]){
 const seq=sequence(start,order)
 return `<h3>技能加点</h3><p>主 ${order[0]} 副 ${order[1]}，有 R 点 R。前三等级按对线情况调整。</p>
 <div class="levels">${seq.map((s,i)=>`<div><small>${i+1}</small><strong class="key${s}">${s}</strong></div>`).join('')}</div>`
}
const resources=new Map()
async function resource(type,v){
 const key=v+type
 if(!resources.has(key)){
  const request=json(cdn+v+'/data/zh_CN/'+type+'.json').catch(e=>{resources.delete(key);throw e})
  resources.set(key,request)
 }
 return resources.get(key)
}
function icon(url){return `<img loading="lazy" alt="" src="${url}" onerror="this.hidden=true">`}
function itemEntry(k,item,v){
 const name=clean(item?.name||labels[k])
 const text=item?.description?.replace(/<br\s*\/?>/gi,' · ').replace(/\{\{[^}]*\}\}/g,'—')
 return `<details><summary>${icon(cdn+v+'/img/item/'+k+'.png')}<span>${name}</span><small>${item?item.gold.total+' 金币':'参考装备'}</small></summary><p>${clean(text||item?.plaintext||'当前未获取到峡谷装备数据。')}</p></details>`
}
function runeEntry(r){
 return `<details><summary>${icon(cdn+'img/'+encodeURI(r.icon))}<span>${clean(r.name)}</span></summary><p>${clean(r.shortDesc||r.longDesc)}</p></details>`
}
function recommended(b,v,items,paths){
 const [key,sub,itemWhy,runeWhy]=b.slice(6)
 const rune=paths?.flatMap(t=>t.slots[0].runes).find(r=>r.id===key)
 return `${levelTable(b)}<h3>出装思路</h3><p>${itemWhy}</p><div class="kit">${b.slice(2,6).map((k,i)=>`<div><small>${['出门','核心一','核心二','可选'][i]}</small>${itemEntry(k,items?.[k],v)}</div>`).join('')}</div>
 <h3>基石与副系</h3><div class="keystone">${rune?icon(cdn+'img/'+encodeURI(rune.icon)):''}<b>${clean(rune?.name||labels[key])}　/　副系${labels[sub]}</b></div><p>${runeWhy}</p>
 <div class="note">上路参考方案，未按胜率排序。点击装备可看属性，符文效果可在符文页查询。</div>`
}
async function renderBuild(el,id,tab){
 const v=version,b=builds[id]
 if(tab===1)el.innerHTML=recommended(b,v)
 else el.innerHTML='<p class="note">正在读取资料…</p>'
 if(tab===1){
  const [gear,runes]=await Promise.allSettled([resource('item',v),resource('runesReforged',v)])
  if(!el.isConnected)return
  el.innerHTML=recommended(b,v,gear.value?.data,runes.value)
  if(!gear.value||!runes.value)el.insertAdjacentHTML('beforeend','<p class="note">部分资料暂不可用，当前显示本地建议。</p>')
  return
 }
 if(tab===4){
  const data=await champion(id,v)
  const skins=data.skins.filter(s=>!s.parentSkin&&Number.isInteger(s.num))
  if(!skins.length)throw Error()
  let n=0
  function draw(){
   const skin=skins[n]
   el.innerHTML=`<div class="splash"><img alt="皮肤原画" src="${cdn}img/champion/splash/${id}_${skin.num}.jpg" onerror="this.replaceWith('这张原画暂不可用')"></div>
    <div class="gallery"><button aria-label="上一张">←</button><div><b>${skin.num?clean(skin.name):'经典原画'}</b><br><small>${n+1} / ${skins.length}</small></div><button aria-label="下一张">→</button></div>
    <select aria-label="选择皮肤">${skins.map((s,i)=>`<option value="${i}" ${i===n?'selected':''}>${s.num?clean(s.name):'经典原画'}</option>`).join('')}</select>`
   el.querySelectorAll('button').forEach((btn,i)=>btn.onclick=()=>{n=(n+(i?1:-1)+skins.length)%skins.length;draw()})
   el.querySelector('select').onchange=e=>{n=Number(e.target.value);draw()}
  }
  draw();return
 }
 if(tab===2){
  const gear=(await resource('item',v)).data
  const entries=Object.entries(gear).filter(([k,t])=>t.maps?.['11']&&t.gold?.purchasable&&t.inStore!==false&&!t.requiredChampion&&t.gold.total>0).sort((a,b)=>b[1].gold.total-a[1].gold.total)
  el.innerHTML=`<label class="search"><input type="search" aria-label="搜索装备" placeholder="搜索峡谷装备，如「黑色切割者」"></label><div class="note">召唤师峡谷 · ${v}　按价格从高到低排列，点击查看说明。</div><div class="library"></div>`
  const input=el.querySelector('input')
  input.oninput=()=>{el.querySelector('.library').innerHTML=entries.filter(([k,t])=>t.name.includes(input.value.trim())).map(([k,t])=>itemEntry(k,t,v)).join('')||'没有找到这件装备。'}
  input.oninput();return
 }
 const paths=await resource('runesReforged',v)
 el.innerHTML=`<select aria-label="符文系">${paths.map((p,i)=>`<option value="${i}">${clean(p.name)}</option>`).join('')}</select><div class="rune-list"></div>`
 const select=el.querySelector('select')
 select.onchange=()=>{el.querySelector('.rune-list').innerHTML=paths[+select.value].slots.map((s,i)=>`<h3>${i?'第 '+i+' 行':'基石符文'}</h3>${s.runes.map(runeEntry).join('')}`).join('')}
 select.onchange()
}
function chapter(id,tab){
 $('overview').hidden=tab!==0
 const host=$('extra')
 host.replaceChildren()
 document.querySelectorAll('.chapters button').forEach(btn=>btn.setAttribute('aria-pressed',String(Number(btn.dataset.i)===tab)))
 if(!tab)return
 const el=document.createElement('div')
 host.append(el)
 renderBuild(el,id,tab).catch(()=>{el.innerHTML=`<p class="note">暂时无法读取 Riot 资料，请检查网络。</p><button class="btn" onclick="chapter('${id}',${tab})">重试</button>`})
}
async function champion(id,v){
 const key=v+'/'+id
 if(!cache.has(key))cache.set(key,(await json(cdn+v+'/data/zh_CN/champion/'+id+'.json')).data[id])
 return cache.get(key)
}

function detail(id){
 opened=id
 const h=hero(id),g=guides[id],pairs=matchups.filter(m=>m[0]===id)
 show(`<div class="cover">${image(h,true)}<div class="eyebrow">${h.id.toUpperCase()}</div><h2>${h.name}</h2>${h.title}　/　${[...h.roles].map(n=>lanes[n]).join(' · ')}</div>
 <div class="body"><div class="chapters">${['打法与技能','出装加点','装备库','符文库','皮肤'].map((title,i)=>i===1&&!builds[id]?'':`<button aria-pressed="${i===0}" data-i="${i}" onclick="chapter('${id}',${i})">${title}</button>`).join('')}</div><div id="overview">${banPanel(id)}${g?`<div class="row">${pairs.map(m=>`<button class="btn" onclick="battle('${id}','${m[1]}')">对线 ${hero(m[1]).name} →</button>`).join('')}</div>
 <h3>${g[0]}</h3><p>${g[1]}</p><h3>连招练习</h3><p class="combo">${g[2]}</p><p>${g[3]}</p><h3>团战思路</h3><p>${g[4]}</p><h3>常见失误</h3><p>${g[5]}</p>`:'<div class="note">基础图鉴 · 此英雄尚未收录详细打法。</div>'}
 <section id="skills"></section></div><div id="extra"></div><div class="row"><button class="btn" onclick="panel.close()">返回图鉴</button><a target="_blank" rel="noopener" href="https://www.leagueoflegends.com/en-us/champions/${({MonkeyKing:'wukong',Renata:'renata-glasc',Nunu:'nunu',JarvanIV:'jarvan-iv',AurelionSol:'aurelion-sol',DrMundo:'dr-mundo',TahmKench:'tahm-kench',MasterYi:'master-yi',LeeSin:'lee-sin',XinZhao:'xin-zhao',MissFortune:'miss-fortune',TwistedFate:'twisted-fate'})[id]||id.toLowerCase()}/">官方英雄页 ↗</a></div></div>`)
 skills(id)
}
const cache=new Map()
async function json(url){
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),9000)
 try{const r=await fetch(url,{signal:controller.signal});if(!r.ok)throw Error(r.status);return await r.json()}finally{clearTimeout(timer)}
}
async function skills(id){
 const box=$('skills')
 box.innerHTML='<h3>技能与技巧</h3><p>正在读取 Riot 技能资料…</p>'
 try{
 const key=version+'/'+id
 const data=await champion(id,version)
 const tips=(arr,label)=>arr?.length?'<h3>'+label+'</h3>'+arr.map(t=>'<p>· '+clean(t)+'</p>').join(''):''
 box.innerHTML=tips(data.allytips,'使用技巧')+tips(data.enemytips,'对抗技巧')+`<h3>技能说明 · ${key.split('/')[0]}</h3>`+[data.passive,...data.spells].map((s,i)=>`<div class="skill"><b>${['被动','Q','W','E','R'][i]}</b><div><strong>${clean(s.name)}</strong><p>${clean(s.description)}</p>${s.cooldownBurn?'<div class="note">基础冷却 '+clean(s.cooldownBurn)+' 秒</div>':''}</div></div>`).join('')
 }catch{box.innerHTML=`<h3>技能说明</h3><p>暂时无法连接 Riot 数据源，联网后可重新加载。</p><br><button class="btn" onclick="skills('${id}')">重新加载</button><br><br>`}
}
function battle(a='Renekton',b){
 opened=''
 const choices=[...new Set(matchups.map(m=>m[0]))], opponents=matchups.filter(m=>m[0]===a).map(m=>m[1])
 b=b||opponents[0]
 const m=matchups.find(m=>m[0]===a&&m[1]===b)
 const reverse=matchups.some(m=>m[1]===a&&m[0]===b)
 const options=(ids,id)=>ids.map(k=>`<option value="${k}" ${k===id?'selected':''}>${hero(k).name}</option>`).join('')
 show(`<div class="body"><div class="eyebrow">上路　/　对线攻略</div><h2>${hero(a).name} vs ${hero(b).name}</h2>
 <div class="pick"><select aria-label="我方英雄" onchange="battle(this.value)">${options(choices,a)}</select>${reverse?`<button aria-label="切换对方视角" title="切换对方视角" onclick="battle('${b}','${a}')">⇄</button>`:'VS'}<select aria-label="对方英雄" onchange="battle('${a}',this.value)">${options(opponents,b)}</select></div>
 <div class="note">左侧为我方，点 ⇄ 换边。以下假设发育接近、打野未介入。</div>
 <h3>${m[2]}</h3>${m.slice(3).map((s,i)=>`<div class="step"><b>${['开局','三级后','六级后','撤退信号'][i]}</b><p>${s}</p></div>`).join('')}
 <div class="row"><button class="btn primary" onclick="detail('${a}')">我方打法</button><button class="btn" onclick="detail('${b}')">对手打法</button><button class="btn" onclick="if(directory)panel.close();else openDirectory()">对线目录</button></div></div>`)
}
$('query').oninput=list
panel.onclick=e=>{if(e.target===panel)panel.close()}
document.onkeydown=e=>{if(e.key==='/'&&!panel.open&&e.target!==$('query')){e.preventDefault();$('query').focus()}}
list()
async function sync(){
 try{
 const v=(await json(cdn+'../api/versions.json'))[0]
 if(!/^\d+\.\d+\.\d+$/.test(v))throw Error()
 const data=(await json(cdn+v+'/data/zh_CN/champion.json')).data
 if(Object.keys(data).length<160)throw Error()
 for(const r of Object.values(data)){
 if(!/^[a-z0-9]+$/i.test(r.id))continue
 const h=hero(r.id)
 if(!h)roster.push({id:r.id,name:clean(r.name),title:clean(r.title),roles:'',aliases:[]})
 else h.aliases.push(r.name,r.title)
 }
 version=v;$('status').textContent='Riot '+version;$('status').classList.add('live');list()
 if(opened&&panel.open)skills(opened)
 }catch{$('status').textContent='本地名录 · '+roster.length}
}
sync()
