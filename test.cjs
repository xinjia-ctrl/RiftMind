const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict')
const elements={},storage={}
const stub={getElementById(id){return elements[id]??={value:'',style:{},classList:{add(){},toggle(){}},showModal(){this.open=true},close(){this.open=false}}},querySelectorAll(){return []}}
const ctx=vm.createContext({document:stub,localStorage:{setItem(k,v){storage[k]=v},getItem(k){return storage[k]}},window:{scrollTo(){}},assert,console,AbortController,setTimeout,clearTimeout,fetch:async()=>{throw Error('offline')}})
for(const file of ['roster.js','guides.js','bans.js','picks.js','app.js'])vm.runInContext(fs.readFileSync(__dirname+'/'+file,'utf8'),ctx)
vm.runInContext(`
assert.equal(roster.length,173)
assert.equal(new Set(roster.map(h=>h.id)).size,173)
for(const [q,id] of Object.entries({'鳄鱼':'Renekton','小炮':'Tristana','青钢影':'Camille',Wukong:'MonkeyKing',ez:'Ezreal'}))assert(matches(hero(id),q))
for(const id of Object.keys(guides)){assert(hero(id));assert.equal(guides[id].length,6);battle(id)}
for(const [a,b,...text] of matchups){assert(guides[a]&&guides[b]);assert.equal(text.length,5);battle(a,b);assert(content.innerHTML.includes(text[0]))}
for(const h of roster){detail(h.id);assert(content.innerHTML.includes(h.name))}
for(let i=1;i<=5;i++){lane=i;list();assert(roster.some(h=>matches(h,'')))}
home();toggle('Gnar',{});favorites();assert.equal($('count').textContent,'1 位英雄');toggle('Gnar',{});assert.equal(saved.size,0)
home()
assert.equal(Object.keys(banAdvice).length,roster.length)
for(const h of roster){
 const rows=banAdvice[h.id]
 assert(rows?.length)
 assert.equal(new Set(rows.map(x=>x.target)).size,rows.length)
 for(const {target,why,reply} of rows){
  assert(hero(target)&&target!==h.id&&why&&reply)
  assert(banPanel(h.id).includes(why))
 }
}
for(const name of ['蒙多','Dr. Mundo','祖安狂人']){
 $('query').value=name;list()
 assert($('cards').innerHTML.includes('剑魔'))
 assert($('cards').innerHTML.includes('格温'))
}
detail('DrMundo');assert(content.innerHTML.includes('建议 Ban'))
assert.equal(findPairs('蒙多打剑魔').length,1)
home();assert(!$('cards').innerHTML.includes('建议 Ban'))
assert.equal(Object.keys(counterPicks).length,roster.length)
for(const h of roster){
 const choices=counterPicks[h.id]
 assert(choices?.length,h.id)
 assert.equal(new Set(choices.map(r=>r.ours)).size,choices.length)
 for(const {ours,plan,risk} of choices){
  assert.notEqual(ours,h.id)
  assert(hero(ours).roles.includes(h.roles[0]),h.id+' vs '+ours)
  assert(pickContent(h.id).includes(plan)&&risk)
 }
}
for(const q of ['谁克制蒙多','对面选了蒙多','蒙多怎么打？','拿谁打Dr. Mundo']){
 $('query').value=q;list()
 const html=$('cards').innerHTML
 assert(html.includes('压补刀就选剑魔')&&html.includes('长回合就选格温'))
 assert(html.includes("battle('Aatrox','DrMundo')")&&html.includes("battle('Gwen','DrMundo')"))
}
assert.equal(heroQuery('蒙多').mode,0)
assert.equal(heroQuery('打野').mode,0)
home()
const keys=new Set(matchups.map(([a,b])=>a+'/'+b))
assert.equal(keys.size,matchups.length)
for(const [a,b] of matchups){
 assert.notEqual(a,b);assert(keys.has(b+'/'+a))
 assert.equal(findPairs('',a,b).length,1)
}
for(const [id,build] of Object.entries(builds)){
 assert(guides[id]);assert(build.slice(2,8).every(v=>labels[v]))
 const levels=sequence(...build),ranks={Q:0,W:0,E:0,R:0}
 levels.forEach((k,i)=>{ranks[k]++;if(k==='R')assert([6,11,16].includes(i+1));else assert(ranks[k]<=Math.ceil((i+1)/2))})
 assert.deepEqual(ranks,{Q:5,W:5,E:5,R:3})
}
assert.equal(findPairs('鳄鱼打盖伦').length,1)
assert.equal(findPairs('剑魔 vs 剑姬')[0][0],'Aatrox')
assert.equal(findPairs('武器 青钢影')[0][0],'Jax')
assert.equal(findPairs('石头人对线纳尔')[0][1],'Gnar')
openDirectory();filterSide(0,'Ornn');filterSide(1,'Camille')
assert.equal($('count').textContent,'1 篇')
swapSides();assert.equal(ally,'Camille')
filterSide(1,'Camille');assert($('cards').innerHTML.includes('未找到'))
home();assert.equal($('count').textContent,'173 位英雄')
console.log(roster.length,Object.keys(guides).length,matchups.length,'OK')
`,ctx)
