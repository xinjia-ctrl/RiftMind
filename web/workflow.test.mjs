import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'
import { createRenderer, nextTick } from 'vue'
import vue from '@vitejs/plugin-vue'
import { build } from 'vite'
import { IDBFactory } from 'fake-indexeddb'
import { fixture } from './src/demo.ts'

// Exercise the real SFCs in memory. No browser, network or player storage is used.
const bundle = await build({
  root:fileURLToPath(new URL('.',import.meta.url)), configFile:false, logLevel:'silent', plugins:[vue()],
  build:{write:false,lib:{entry:'src/App.vue',formats:['cjs'],fileName:'check'},
    rollupOptions:{external:['vue'],output:{exports:'named'}}}
})
const code=bundle[0].output.find(c=>c.isEntry).code
const storage=()=>{
  const map=new Map()
  return {getItem:k=>map.get(k)??null,setItem:(k,v)=>map.set(k,v),removeItem:k=>map.delete(k),map}
}
const element=(tag='',text='')=>({
  tag,text,tagName:tag.toUpperCase(),children:[],style:{},listeners:{},props:{},value:'',
  getRootNode(){return {}},scrollIntoView(){},focus(){},close(){},addEventListener(k,fn){this.listeners[k]=fn},
  get options(){return this.children.filter(n=>n.tag==='option')}
})
function remove(node){
  if(!node.parent) return
  node.parent.children.splice(node.parent.children.indexOf(node),1)
  node.parent=null
}
const renderer=createRenderer({
  createElement:tag=>element(tag),createText:t=>element('',t),createComment:()=>element(),
  insert(n,parent,before){
    remove(n)
    n.parent=parent
    parent.children.splice(before?parent.children.indexOf(before):parent.children.length,0,n)
  },remove,parentNode:n=>n.parent,nextSibling:n=>n.parent?.children[n.parent.children.indexOf(n)+1],
  setScopeId(){},setText(n,t){n.text=t},setElementText(n,t){n.text=t;n.children=[]},
  patchProp(n,k,old,v){n.props[k]=v;if(k==='value') n.value=v},
  insertStaticContent(t,parent,before){
    const n=element('static',t)
    n.parent=parent
    parent.children.splice(before?parent.children.indexOf(before):parent.children.length,0,n)
    return [n,n]
  }
})
function all(n){
  if(n.style.display==='none')return []
  return [n,...n.children.flatMap(all)]
}
const text=n=>all(n).map(c=>c.text).join('').trim()
async function settle(){
  await nextTick()
  await new Promise(resolve=>setImmediate(resolve))
  await nextTick()
}
async function mount(t,protocol,fetch,localStorage=storage(),window={scrollTo(){}}){
  globalThis.Document=class {}
  globalThis.ShadowRoot=class {}
  t.after(()=>{delete globalThis.Document;delete globalThis.ShadowRoot})
  const page=element('root')
  const env={location:{protocol,origin:'http://localhost',search:'',hash:''},window,
    document:{addEventListener(){},removeEventListener(){}},localStorage,sessionStorage:storage(),fetch}
  const mod={exports:{}}
  // Vite emitted only project code. Inject isolated fakes in place of the browser globals.
  new Function('require','module','exports',...Object.keys(env),code)(
    createRequire(import.meta.url),mod,mod.exports,...Object.values(env))
  const app=renderer.createApp(mod.exports.default)
  t.after(()=>app.unmount())
  app.mount(page)
  await settle()
  const find=(tag,f=()=>true)=>{
    const el=all(page).find(n=>n.tag===tag && f(n))
    assert.ok(el,'Missing '+tag+' in '+text(page).slice(0,300))
    return el
  }
  return {
    localStorage,find,view:()=>text(page),
    async click(label){
      const b=find('button',n=>text(n).startsWith(label))
      assert.ok(!b.props.disabled,'Disabled '+label)
      await b.props.onClick({})
      await settle()
    },
    async enter(id){
      const field=find('input',n=>n.props.placeholder==='游戏名#标签')
      field.value=id
      field.listeners.input({target:field})
      await settle()
    },
    async submit(){
      find('form').props.onSubmit({preventDefault(){}})
      await settle()
    }
  }
}
test('standalone home → three demos → home makes no fetch or storage writes',async t=>{
  const requests=[]
  const ui=await mount(t,'file:',url=>requests.push(url))
  assert.match(ui.view(),/下一局，练什么/)
  await ui.click('体验一场复盘')
  assert.match(ui.view(),/6:42 阵亡/)
  await ui.click('保存为下局提醒')
  await ui.click('模拟下一场')
  await ui.click('模拟下一场')
  await ui.click('开始三场训练')
  for(let n=1;n<=3;n++) await ui.click('模拟第 '+n)
  assert.match(ui.view(),/1\/3 场 → 2\/3 场/)
  await ui.click('兰博')
  assert.match(ui.view(),/-12 刀/)
  await ui.click('青钢影')
  assert.match(ui.view(),/暂时只有结算数据/)
  await ui.click('模拟重新读取')
  assert.match(ui.view(),/开始三场训练/)
  await ui.click('退出演示')
  assert.match(ui.view(),/下一局，练什么/)
  assert.deepEqual(requests,[])
  assert.equal(ui.localStorage.map.size,0)
})

test('real workflow with mocked Riot responses reads one timeline, saves, bulk imports, and separates users',async t=>{
  const {game,report}=fixture(0)
  const games=[2,1,3].map(started=>({...game,started,id:'JP1_'+started}))
  const calls=[]
  const safeReport={...report,events:report.events.slice(1),deaths:report.deaths.slice(1)}
  const ui=await mount(t,'http:',async (url,init)=>{
    const body=init?.body && JSON.parse(init.body)
    calls.push([url,body])
    const data={
      '/api/v1/capabilities':{riot:true,deepseek:false,vector:false},
      '/api/v1/riot/history':{games,skipped:0,snapshot:'demo'},
      '/api/v1/riot/review':['JP1_4','JP1_5'].includes(body?.id)?safeReport:report,
      '/api/v1/background':{running:false,state:{message:'',reports:[],enabled:false}},
      '/api/v1/coach/agent/jobs/mode':{mode:'local'}
    }[url]
    return Response.json(data??{},{status:data?200:404})
  })
  const reads=()=>calls.filter(([url])=>url.endsWith('/riot/review')).map(([,b])=>b.id)
  await ui.enter('Player#JP1')
  await ui.submit()
  assert.deepEqual(reads(),['JP1_3'])
  assert.match(ui.view(),/6:42 阵亡/)
  await ui.click('查看完整时间线')
  assert.match(ui.view(),/回看 6:12 – 6:42/)
  await ui.click('保存为下局提醒')
  const rows=()=>JSON.parse(ui.localStorage.getItem('rm.profile.v1.player#jp1'))
  assert.ok(rows()[0].reminder)
  await ui.click('查看训练进度')
  await ui.click('批量加入画像')
  assert.deepEqual(reads(),['JP1_3','JP1_1','JP1_2'])
  assert.equal(rows().length,3)
  assert.match(ui.view(),/已在画像中/)
  await ui.click('开始三场训练')
  const plan=JSON.parse(ui.localStorage.getItem('rm.plan.v1.player#jp1'))
  assert.deepEqual(plan.before,[0,0,0])
  const clock=t.mock.method(Date,'now',()=>plan.start+100000)
  games.splice(0,games.length,...[6,5,4].map(n=>({...game,started:plan.start+n*1000,id:'JP1_'+n,
    deaths:n===6?game.deaths:game.deaths-1})))
  await ui.submit()
  assert.equal(reads().length,3,'training history refresh should wait for explicit import')
  await ui.click('批量加入画像')
  assert.deepEqual(reads().slice(-3),['JP1_4','JP1_5','JP1_6'])
  assert.match(ui.view(),/0\/3 场 → 2\/3 场/)
  await ui.click('归档本轮')
  const archived=JSON.parse(ui.localStorage.getItem('rm.plan.v1.player#jp1.history'))
  assert.deepEqual(archived[0].before,[0,0,0])
  assert.deepEqual(archived[0].results.map(r=>r.value),[1,1,0])
  assert.equal(ui.localStorage.getItem('rm.plan.v1.player#jp1'),null)
  await ui.click('个人首页')
  assert.match(ui.view(),/下局提醒/)
  await ui.enter('Other#JP1')
  assert.doesNotMatch(ui.view(),/下局提醒/)
  await ui.submit()
  assert.match(ui.view(),/已有 0 \/ 3 场/)
  clock.mock.restore()
  assert.equal(rows().length,6)
  assert.ok(!calls.some(([url,b])=>b && url.includes('/coach/')))
})
test('missing timeline lets the player retry or switch games without a paid request',async t=>{
  const {game,report}=fixture(0)
  const reads=[]
  const ui=await mount(t,'http:',async (url,init)=>{
    if(url.endsWith('/capabilities'))return Response.json({riot:true,deepseek:false,vector:false})
    if(url.endsWith('/riot/history'))return Response.json({snapshot:'test',skipped:0,games:[
      {...game,id:'JP1_2'},{...game,id:'JP1_1',started:1}
    ]})
    if(url.endsWith('/riot/review')){
      reads.push(JSON.parse(init.body).id)
      if(reads.length===1)return Response.json({error:'时间线读取失败'},{status:502})
      return Response.json(report)
    }
    return Response.json({}, {status:404})
  })
  await ui.enter('Test#JP1')
  await ui.submit()
  assert.match(ui.view(),/时间线读取失败/)
  assert.doesNotMatch(ui.view(),/保存为下局提醒/)
  await ui.click('重新读取时间线')
  assert.match(ui.view(),/保存为下局提醒/)
  assert.equal(ui.find('select',n=>n.props['aria-label']==='追问场次').selectedIndex,0)
  const pick=ui.find('select',n=>n.props.id==='selected-match')
  pick.props.onChange({target:{value:'JP1_1'}})
  await settle()
  await ui.click('追问本局')
  assert.equal(ui.find('select',n=>n.props['aria-label']==='追问场次').selectedIndex,1)
  assert.doesNotMatch(ui.view(),/请 DeepSeek 复盘/)
  assert.deepEqual(reads,['JP1_2','JP1_2','JP1_1'])
  assert.equal(ui.localStorage.map.size,0)
})

test('background import is explicit, account-scoped, ordered and idempotent',async t=>{
  const {game,report}=fixture(1)
  const reports=[3,1,2].map(started=>({
    game:{...game,id:'JP1_'+started,started},timeline:report,coaching:{advice:{title:'test'}}
  }))
  const ui=await mount(t,'http:',async url=>{
    if(url.endsWith('/capabilities'))return Response.json({riot:false,deepseek:false,vector:false})
    if(url.endsWith('/background'))return Response.json({running:false,
      state:{enabled:false,query:{riotId:'test#jp1',queue:420},message:'',reports}})
    return Response.json({}, {status:404})
  })
  await ui.click('训练中心')
  await ui.enter('Other#JP1')
  await ui.click('读取本机画像')
  assert.doesNotMatch(ui.view(),/导入后台记录/)
  await ui.enter('Test#JP1')
  await ui.click('读取本机画像')
  assert.equal(ui.localStorage.map.size,0)
  await ui.click('导入后台记录')
  assert.match(ui.view(),/已导入 3 场/)
  await ui.click('导入后台记录')
  assert.match(ui.view(),/已导入 0 场，跳过 3 场/)
  assert.equal(ui.localStorage.map.size,1)
  const rows=JSON.parse(ui.localStorage.getItem('rm.profile.v1.test#jp1'))
  assert.deepEqual(rows.map(r=>r.started),[3,2,1])
})

async function trainingTabs(t,browser={}){
  const shared=storage()
  const {game,report}=fixture(1)
  const key='rm.plan.v1.test#jp1'
  const rows=()=>JSON.parse(shared.getItem('rm.profile.v1.test#jp1'))
  const plan=()=>JSON.parse(shared.getItem(key))
  async function tab(ids){
    const events=new EventTarget()
    const reports=ids.map(started=>({
      game:{...game,id:'JP1_'+started,started},timeline:report,coaching:{advice:{title:'test'}}
    }))
    const ui=await mount(t,'http:',async url=>{
      if(url.endsWith('/capabilities'))return Response.json({riot:false,deepseek:false,vector:false})
      if(url.endsWith('/background'))return Response.json({running:false,
        state:{enabled:false,query:{riotId:'test#jp1',queue:420},message:'',reports}})
      return Response.json({}, {status:404})
    },shared,Object.assign(events,browser,{scrollTo(){}}))
    await ui.click('训练中心')
    await ui.enter('Test#JP1')
    await ui.click('读取本机画像')
    return {...ui,async sync(){
      events.dispatchEvent(Object.assign(new Event('storage'),{key}))
      await settle()
    }}
  }
  const seed=await tab([1,2,3])
  await seed.click('导入后台记录')
  await seed.click('开始三场训练')
  // The Vue start event does not await its parent's IndexedDB lock.
  for(let i=0;i<100 && !plan();i++)await settle()
  const start=plan().start
  t.mock.method(Date,'now',()=>start+10000)
  return {shared,key,plan,rows,tab,start}
}

test('两个 Vue 标签页延迟接收存储通知也能合并同一轮的比赛',async t=>{
  const {shared,key,plan,rows,tab,start}=await trainingTabs(t)
  const a=await tab([start+1]),b=await tab([start+2]),stale=await tab([start+4])
  assert.match(b.view(),/本轮已记录 0\/3/)
  await a.click('导入后台记录')
  assert.equal(plan().results.length,1)
  await b.click('导入后台记录')
  assert.deepEqual(plan().results.map(r=>r.started),[start+1,start+2])
  assert.equal(rows().length,5)
  await a.sync()
  assert.match(a.view(),/本轮已记录 2\/3/)
  await a.click('导入后台记录')
  assert.equal(plan().results.length,2)
  const c=await tab([start+3])
  await c.click('导入后台记录')
  await c.click('归档本轮')
  await stale.click('导入后台记录')
  assert.equal(rows().length,7)
  await b.click('导入后台记录')
  await a.sync()
  assert.equal(plan(),null)
  assert.match(a.view(),/已完成的训练 · 1 轮/)
  assert.equal(JSON.parse(shared.getItem(key+'.history'))[0].results.length,3)
})

for(const mode of ['Web Locks','IndexedDB']){
  test(mode+' 串行处理并发导入，同一局只计一次',async t=>{
    const calls=[]
    let tail=Promise.resolve()
    const locks={request(key,fn){
      calls.push(key)
      tail=tail.then(fn)
      return tail
    }}
    const browser=mode==='Web Locks'?{navigator:{locks}}:{indexedDB:new IDBFactory()}
    const {plan,rows,tab,start}=await trainingTabs(t,browser)
    const a=await tab([start+1]),b=await tab([start+2]),duplicate=await tab([start+1])
    await Promise.all([a,b,duplicate].map(page=>page.click('导入后台记录')))
    assert.equal(rows().length,5)
    assert.deepEqual(plan().results.map(r=>r.started),[start+1,start+2])
    assert.ok([a,duplicate].some(ui=>ui.view().includes('已在画像中')))
    if(mode==='Web Locks'){
      assert.ok(calls.length>=7)
      assert.deepEqual([...new Set(calls)],['rm.profile.v1.test#jp1'])
    }
  })
}

test('进度写入失败会撤销画像更新，并显示失败',async t=>{
  const {shared,key,plan,rows,tab,start}=await trainingTabs(t)
  const a=await tab([start+1])
  const write=shared.setItem
  shared.setItem=(k,v)=>{
    if(k===key)throw Error('quota')
    write(k,v)
  }
  await a.click('导入后台记录')
  assert.equal(rows().length,3)
  assert.equal(plan().results.length,0)
  assert.match(a.view(),/本机保存失败/)
  assert.match(a.view(),/已导入 0 场/)
})

for(const cloud of [false,true]){
  test((cloud?'云端':'本地')+'单局追问选择小龙后直接按原问题解读',async t=>{
    const {game,report}=fixture(0)
    const turns=[]
    const ui=await mount(t,'http:',async (url,init)=>{
      if(url.endsWith('/follow-up')){
        const body=JSON.parse(init.body)
        turns.push(body)
        assert.equal(init.headers['X-RiftMind-Cloud'],cloud?'1':undefined)
        return Response.json(body.previous?
          {anchor:body.previous,title:'第2次小龙',facts:['敌方拿下'],advice:'请回看',choices:[]}:
          {anchor:null,title:'请确认',facts:[],advice:'请选择',choices:['第1次小龙（6:20）','第2次小龙（12:40）']})
      }
      const data={
        '/api/v1/capabilities':{riot:true,deepseek:true,vector:false},
        '/api/v1/riot/history':{games:[game],skipped:0,snapshot:'demo'},
        '/api/v1/riot/review':report,
        '/api/v1/background':{running:false,state:{message:'',reports:[],enabled:false}},
        '/api/v1/coach/agent/jobs/mode':{mode:'local'}
      }[url]
      return Response.json(data??{},{status:data?200:404})
    })
    await ui.enter('Player#JP1')
    await ui.submit()
    await ui.click('多场复盘')
    await ui.click('追问当前对局')
    const input=ui.find('input',n=>n.props['aria-label']==='单局追问内容')
    input.value='那条小龙我应该去吗？'
    input.listeners.input({target:input})
    await settle()
    if(cloud)await ui.click('DeepSeek 解读 · 最多 1 次')
    else{
      ui.find('form',n=>all(n).includes(input)).props.onSubmit({preventDefault(){}})
      await settle()
    }
    assert.equal(turns.length,1)
    await ui.click('第2次小龙（12:40）')
    assert.equal(turns.length,2)
    assert.deepEqual(turns[1].previous,{topic:'小龙',ordinal:2})
    assert.equal(turns[1].question,'那条小龙我应该去吗？')
    assert.equal(turns[1].cloud,cloud)
    assert.match(ui.view(),/敌方拿下/)
  })
}

test('account switches isolate pending goals, attempts and legacy guest records',async t=>{
  const db=storage()
  const key='rm.training.v1'
  const a=key+'.account.a#jp1', b=key+'.account.b#jp1'
  const seed=(k,note)=>db.setItem(k,JSON.stringify([{id:'shared-id',ally:'Gnar',enemy:'',
    topic:'防抓',source:'review',text:note,date:'2026-12-28',done:false,attempts:[]}]))
  seed(key,'访客旧目标')
  seed(a,'甲的任务')
  seed(b,'乙的任务')
  const ui=await mount(t,'file:',()=>assert.fail('offline'),db)
  await ui.click('训练中心')
  assert.match(ui.view(),/访客旧目标/)
  await ui.enter(' A#JP1 ')
  assert.match(ui.view(),/甲的任务/)
  assert.doesNotMatch(ui.view(),/访客旧目标|乙的任务/)
  await ui.click('本局执行了')
  await ui.enter('B#jp1')
  assert.match(ui.view(),/乙的任务/)
  assert.doesNotMatch(ui.view(),/甲的任务|访客旧目标/)
  assert.equal(JSON.parse(db.getItem(a))[0].attempts.length,1)
  assert.deepEqual(JSON.parse(db.getItem(b))[0].attempts,[])
  await ui.enter('')
  assert.match(ui.view(),/访客旧目标/)
  assert.deepEqual(JSON.parse(db.getItem(key))[0].attempts,[])
})

test('training backup round trip never replaces a non-empty local profile',async t=>{
  const db=storage(), key='rm.profile.v1.test#jp1'
  const rows=[{id:'JP1_1',started:1,champion:'Gnar',role:'TOP',multi:0,early:false,gap:-100}]
  let snapshot={version:'0',payload:null}
  const ui=await mount(t,'http:',async(url,init)=>{
    if(url.endsWith('/training/backup')){
      assert.equal(init.headers['X-RiftMind-Training'],'1')
      const req=JSON.parse(init.body)
      assert.equal(req.account,'test#jp1')
      if(req.operation==='save'){
        assert.equal(req.expected,'0')
        snapshot={version:'1',payload:req.payload}
      }else assert.equal(req.operation,'read')
      return Response.json(snapshot)
    }
    return Response.json({riot:false,deepseek:false,vector:false})
  },db)
  await ui.click('训练中心')
  await ui.enter('Test#JP1')
  db.setItem(key,JSON.stringify(rows))
  await ui.click('读取本机画像')
  await ui.click('备份画像')
  assert.deepEqual(JSON.parse(snapshot.payload).rows,rows)
  await ui.click('恢复到空画像')
  assert.match(ui.view(),/只能恢复到空画像/)
  db.removeItem(key)
  await ui.click('恢复到空画像')
  assert.deepEqual(JSON.parse(db.getItem(key)),rows)
})

async function syncFixture(t,respond){
  const db=storage(), events=Object.assign(new EventTarget(),{scrollTo(){}})
  const key='rm.profile.v1.a#jp1'
  const row={id:'JP1_1',started:1,champion:'Gnar',role:'TOP',multi:0,early:false,gap:-100,reminder:'看小地图'}
  db.setItem(key,JSON.stringify([row]))
  const calls=[]
  const ui=await mount(t,'http:',async(url,init)=>{
    if(url.endsWith('/training/backup')){
      const req=JSON.parse(init.body)
      calls.push(req)
      return respond(req,init.signal)
    }
    return Response.json({riot:false,deepseek:false,vector:false})
  },db,events)
  await ui.click('训练中心')
  await ui.enter('A#JP1')
  await ui.click('读取本机画像')
  assert.equal(calls.length,0)
  return {db,ui,key,events,calls}
}

async function until(condition){
  for(let n=0;n<150 && !condition();n++)await new Promise(resolve=>setTimeout(resolve,15))
  assert.ok(condition(),'expected sync state')
}

test('automatic persistence retries offline edits with the same revision and stops on conflict',async t=>{
  let attempts=0
  const {db,ui,key,events,calls}=await syncFixture(t,req=>{
    if(req.operation==='read')return Response.json({version:'0'})
    if(++attempts===1)throw Error('offline')
    if(attempts===2)return Response.json({version:'v1',payload:req.payload})
    return new Response(null,{status:409})
  })
  await ui.click('开启自动保存')
  await until(()=>ui.view().includes('秒后重试'))
  events.dispatchEvent(new Event('online'))
  await until(()=>ui.view().includes('已自动保存到本机服务'))
  assert.deepEqual(calls[1],calls[2])
  await ui.click('移除提醒')
  await until(()=>ui.view().includes('版本冲突'))
  assert.equal(calls[3].expected,'v1')
  assert.equal(JSON.parse(calls[3].payload).rows[0].reminder,undefined)
  assert.equal(JSON.parse(db.getItem(key))[0].reminder,undefined)
  events.dispatchEvent(new Event('online'))
  await settle()
  assert.equal(calls.length,4)
  assert.equal(db.getItem('rm.training-sync.v1.a#jp1'),null)
})

test('account change cancels a pending automatic save and resumes only for the original account',async t=>{
  let inflight
  const {ui,calls}=await syncFixture(t,(req,signal)=>{
    if(req.operation==='read')return Response.json({version:'0'})
    if(inflight)return Response.json({version:'v1',payload:req.payload})
    inflight=signal
    return new Promise((_,reject)=>signal.addEventListener('abort',()=>reject(Error('aborted'))))
  })
  await ui.click('开启自动保存')
  await until(()=>inflight)
  await ui.enter('B#JP1')
  await ui.click('读取本机画像')
  assert.ok(inflight.aborted)
  await ui.enter('A#JP1')
  await ui.click('读取本机画像')
  await until(()=>ui.view().includes('已自动保存到本机服务'))
  assert.deepEqual(calls.map(c=>c.account),Array(3).fill('a#jp1'))
  assert.deepEqual(calls[1],calls[2])
})

test('enabling auto save cannot silently replace a different backup',async t=>{
  const {ui,calls}=await syncFixture(t,()=>Response.json({version:'1',payload:'{"rows":[],"history":[]}'}))
  await ui.click('开启自动保存')
  assert.match(ui.view(),/已有不同的服务备份/)
  assert.deepEqual(calls.map(c=>c.operation),['read'])
})

test('an edit during an active save gets the acknowledged version on the next write',async t=>{
  let release
  const {ui,calls}=await syncFixture(t,req=>{
    if(req.operation==='read')return Response.json({version:'0'})
    if(req.expected==='0')return new Promise(resolve=>{
      release=()=>resolve(Response.json({version:'1',payload:req.payload}))
    })
    return Response.json({version:'2',payload:req.payload})
  })
  await ui.click('开启自动保存')
  await until(()=>release)
  await ui.click('移除提醒')
  release()
  await until(()=>calls.length===3)
  assert.equal(calls[2].expected,'1')
  assert.equal(JSON.parse(calls[1].payload).rows[0].reminder,'看小地图')
  assert.equal(JSON.parse(calls[2].payload).rows[0].reminder,undefined)
})

test('home and training agree on the memory-adjusted focus without changing a saved plan',async t=>{
  const db=storage(),now=Date.now()
  const scope={champion:'Gnar',role:'TOP',queue:420}
  const rows=[1,2,3].map(i=>({...scope,id:'JP1_'+i,started:now-i,early:false,gap:-240,csDiff:-12,multi:0}))
  const history=[1,2,3].map(i=>({...scope,metric:'gold',baseline:0,start:now-i*86400000,
    results:[1,2,3].map(n=>({id:'old-'+i+'-'+n,started:now-i*86400000+n,value:-200}))}))
  db.setItem('rm.profile.v1.test#jp1',JSON.stringify(rows))
  db.setItem('rm.plan.v1.test#jp1.history',JSON.stringify(history))
  const ui=await mount(t,'file:',()=>assert.fail('local only'),db)
  await ui.click('训练中心')
  await ui.enter('Test#JP1')
  await ui.click('读取本机画像')
  const chosen=/10 分钟对位经济差 · 训练前 -240 金/
  assert.match(ui.view(),chosen)
  assert.match(ui.view(),/仅看近期三场会推荐10 分钟对位补刀差/)
  await ui.click('个人首页')
  assert.match(ui.view(),chosen)
  await ui.click('训练中心')
  await ui.click('开始三场训练')
  const saved=JSON.parse(db.getItem('rm.plan.v1.test#jp1'))
  assert.equal(saved.metric,'gold')
  assert.deepEqual(saved.results,[])
  assert.deepEqual(JSON.parse(db.getItem('rm.plan.v1.test#jp1.history')),history)
})

for(const backend of ['locks','indexedDB','fallback'])test('two tabs retain both goal attempts and reject stale undo: '+backend,async t=>{
  const db=storage(),key='rm.training.v1.account.a#jp1'
  db.setItem(key,JSON.stringify([{id:'test',ally:'Gnar',enemy:'',topic:'防抓',source:'review',
    text:'看小地图',date:'2026-12-28',done:false,attempts:[]}]))
  let tail=Promise.resolve()
  const locks={request:(_,run)=>tail=tail.then(run)}
  const browser=backend==='locks'?{navigator:{locks}}:backend==='indexedDB'?{indexedDB:new IDBFactory()}:{}
  async function tab(){
    const ui=await mount(t,'file:',()=>assert.fail('offline'),db,{...browser,scrollTo(){}})
    await ui.click('训练中心')
    await ui.enter('A#JP1')
    return ui
  }
  const a=await tab(),b=await tab()
  const attempts=()=>JSON.parse(db.getItem(key))[0].attempts.map(x=>x.success)
  await a.click('本局执行了')
  await b.click('本局未执行')
  assert.deepEqual(attempts(),[false,true])
  await a.click('撤销最近一次')
  assert.deepEqual(attempts(),[false,true])
  // Re-serializing identical data must not invalidate the current tab's undo.
  const [row]=JSON.parse(db.getItem(key))
  const reorder=value=>Object.fromEntries(Object.entries(value).reverse())
  row.attempts=row.attempts.map(reorder)
  db.setItem(key,JSON.stringify([reorder(row)]))
  await b.click('撤销最近一次')
  assert.deepEqual(attempts(),[true])
})

test('逐局自评可撤销并随对局保留到归档，过期页面无法覆盖',async t=>{
  const {shared,key,plan,tab,start}=await trainingTabs(t)
  const ui=await tab([start+1,start+2,start+3])
  await ui.click('导入后台记录')
  const stale=await tab([])
  await ui.click('已执行')
  assert.equal(plan().results[0].executed,true)
  await stale.click('未执行')
  assert.equal(plan().results[0].executed,true)
  assert.match(stale.view(),/逐局自评未保存/)
  await ui.click('撤销自评')
  assert.equal(plan().results[0].executed,undefined)
  await ui.click('未执行')
  assert.match(ui.view(),/自评执行率 0%/)
  await ui.click('归档本轮')
  assert.equal(JSON.parse(shared.getItem(key+'.history'))[0].results[0].executed,false)
  assert.match((await tab([])).view(),/已执行 0 \/ 已评价 1 场/)
})
