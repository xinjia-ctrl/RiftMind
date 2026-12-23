const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict')
const elements={},storage={}
const stub={getElementById(id){return elements[id]??={value:'',style:{},classList:{add(){}},showModal(){this.open=true},close(){this.open=false}}},querySelectorAll(){return []}}
const ctx=vm.createContext({document:stub,localStorage:{setItem(k,v){storage[k]=v},getItem(k){return storage[k]}},window:{scrollTo(){}},assert,console,AbortController,setTimeout,clearTimeout,fetch:async()=>{throw Error('offline')}})
for(const file of ['roster.js','guides.js','app.js'])vm.runInContext(fs.readFileSync(__dirname+'/'+file,'utf8'),ctx)
vm.runInContext(`
assert.equal(roster.length,173)
assert.equal(new Set(roster.map(h=>h.id)).size,173)
for(const [q,id] of Object.entries({'鳄鱼':'Renekton','小炮':'Tristana','青钢影':'Camille',Wukong:'MonkeyKing',ez:'Ezreal'}))assert(matches(hero(id),q))
for(const id of Object.keys(guides)){assert(hero(id));assert.equal(guides[id].length,6);battle(id)}
for(const [a,b,...text] of matchups){assert(guides[a]&&guides[b]);assert.equal(text.length,5);battle(a,b);assert(content.innerHTML.includes(text[0]))}
for(const h of roster){detail(h.id);assert(content.innerHTML.includes(h.name))}
for(let i=1;i<=5;i++){lane=i;list();assert(roster.some(h=>matches(h,'')))}
home();toggle('Gnar',{});favorites();assert.equal($('count').textContent,'1 位英雄');toggle('Gnar',{});assert.equal(saved.size,0)
console.log(roster.length,Object.keys(guides).length,matchups.length,'OK')
`,ctx)
