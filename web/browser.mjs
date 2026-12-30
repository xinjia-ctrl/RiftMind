import assert from 'node:assert/strict'
import {writeFile,readFile,rm} from 'node:fs/promises'
import { spawn } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { once } from 'node:events'
import { chromium } from 'playwright'

const ops = process.argv.includes('--ops')
const evidence=new URL('../server/target/browser-checks.json',import.meta.url)
const scenarios=[]
function passed(id,name){scenarios.push(id);console.log(name)}
if(!ops)await rm(evidence,{force:true})
const password = randomBytes(24).toString('hex')
const server = spawn('java', ['-jar', 'target/riftmind-7.2.0.jar', '--server.port=0', ...(ops ? ['--spring.profiles.active=ops'] : [])], {
  cwd: '../server',
  env: { PATH: process.env.PATH, JAVA_HOME: process.env.JAVA_HOME, RIFTMIND_LOCAL_TOKEN: password },
  stdio: ['ignore', 'pipe', 'inherit']
})
let browser
try {
  const port = await new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(Error('Spring Boot startup timeout')), 45000)
    let log = ''
    server.stdout.on('data', chunk => {
      log += chunk
      const match = log.match(/Tomcat started on port (\d+)/)
      if (match) { clearTimeout(timeout); resolve(match[1]) }
    })
    server.once('exit', () => { clearTimeout(timeout); reject(Error(log)) })
    server.once('error', err => { clearTimeout(timeout); reject(err) })
  })
  const origin = 'http://127.0.0.1:' + port
  for (const path of ['/', '/api/v1/catalog', '/api/v1/training/backup']) {
    const method = path.endsWith('backup') ? 'POST' : 'GET'
    assert.equal((await fetch(origin + path, { method })).status, 401)
  }
  const auth = 'Basic ' + Buffer.from('riftmind:' + password).toString('base64')
  const status = async headers => (await fetch(origin + '/', { headers })).status
  assert.equal(await status({ Authorization: auth + 'x' }), 401)
  assert.equal(await status({ Authorization: auth, Origin: 'https://example.org' }), 403)
  if (ops) {
    const headers = { Authorization: auth }
    assert.equal((await fetch(origin + '/actuator/prometheus')).status, 401)
    const response = await fetch(origin + '/actuator/prometheus', { headers })
    assert.equal(response.status, 200)
    assert.match(await response.text(), /jvm_memory_used_bytes/)
    assert.equal((await fetch(origin + '/actuator/env', { headers })).status, 404)
    const health = await fetch(origin + '/actuator/health', { headers })
    assert.equal((await health.json()).status, 'UP')
  }
  browser = await chromium.launch(process.platform === 'darwin' ? { channel: 'chrome' } : {})
  const page = await browser.newPage({ httpCredentials: { username: 'riftmind', password, origin } })
  await page.route('**/*', route => new URL(route.request().url()).origin === origin
    ? route.continue() : route.abort())
  const catalog = page.waitForResponse(r => r.url() === origin + '/api/v1/catalog' && r.ok())
  await page.goto(origin)
  await catalog
  async function training() {
    await page.getByRole('navigation').getByText('训练中心').click()
    await page.locator('summary').filter({ hasText: '待练目标与手动打卡' }).click()
    await page.locator('.history .training summary').first().click()
    await page.locator('.history .training').getByLabel('包含已完成').check()
  }
  await training()
  const goal = '留位移躲二段钩索'
  await page.locator('.history .training').getByLabel('训练英雄').selectOption('Gnar')
  await page.locator('.history .training').getByLabel('下局目标').fill(goal)
  await page.getByRole('button', { name: '记录目标', exact: true }).click()
  await page.getByRole('button', { name: '标记完成' }).click()
  await page.getByRole('button', { name: '重新练习' }).waitFor()
  await page.reload()
  await training()
  await page.locator('.history .training').getByText(goal, { exact: true }).waitFor()
  await page.getByRole('button', { name: '重新练习' }).waitFor()
  passed('training-persistence','Browser authentication and training persistence passed')
  if (!ops) {
    const admin=await browser.newPage({httpCredentials:{username:'riftmind',password,origin}})
    admin.setDefaultTimeout(8000)
    await admin.route('**/*',r=>new URL(r.request().url()).origin===origin?r.continue():r.abort())
    await admin.goto(origin+'/admin.html#patch')
    const compareFiles=async()=>{
      await admin.getByText('或选择本机 Data Dragon 文件').click()
      const to=admin.locator('#to')
      await admin.waitForFunction(()=>document.querySelector('#to')?.value)
      const next=await to.inputValue()
      const from=admin.locator('#from')
      if(!await from.inputValue())await from.fill((Number(next.split('.')[0])-1)+'.24.1')
      for(const [key,version,hp] of [['oldFile',await from.inputValue(),10],['newFile',next,11]]){
        await admin.locator('#'+key).setInputFiles({name:'champion.json',mimeType:'application/json',
          buffer:Buffer.from(JSON.stringify({type:'champion',version,data:{Gnar:{stats:{hp}}}}))})
      }
      await admin.locator('#offline').click()
      await admin.locator('#notice').filter({hasText:'1 个对象变化'}).waitFor()
      await admin.locator('#affected article').filter({hasText:'纳尔 · Gnar'}).first().waitFor()
    }
    await compareFiles()
    assert.equal(await admin.locator('#save').isVisible(),false)
    const catalogData=await page.evaluate(async()=>await (await fetch('/api/v1/catalog')).json())
    const patch=await admin.locator('#to').inputValue()
    await admin.route(origin+'/api/v1/catalog',route=>route.fulfill({json:catalogData,headers:{'X-RiftMind-Source':'mysql','X-RiftMind-Patch':patch}}))
    await admin.route(origin+'/api/v1/capabilities',route=>route.fulfill({json:{deepseek:true}}))
    await admin.route(origin+'/api/editor/workflow',route=>route.fulfill({json:{patch,queue:[],
      coverage:catalogData.heroes.map(h=>({hero:h.id,gaps:[],matches:0,bans:0,picks:0}))}}))
    await admin.route(origin+'/api/editor/workflow/revise',route=>{
      const request=route.request().postDataJSON()
      assert.equal(request.original.ally,'Gnar')
      assert.ok(request.evidence.some(line=>line.includes('hp')))
      assert.equal(route.request().headers()['x-riftmind-cloud'],'1')
      return route.fulfill({json:{...request.original,title:'模拟修订标题'}})
    })
    await admin.goto(origin+'/admin.html?hero=Gnar#patch')
    await compareFiles()
    await admin.locator('#affected article').filter({hasText:'纳尔 · Gnar'}).first().getByText('打开攻略').click()
    admin.once('dialog',d=>d.accept())
    await admin.getByText('按差异起草修订').first().click()
    await admin.locator('#msg').filter({hasText:'修订已填入草稿'}).waitFor()
    await admin.locator('#save').click()
    await admin.locator('#diff').getByText(/发布后.*模拟修订标题/).waitFor()
    await admin.close()
    passed('patch-preview','Patch comparison and mocked revision preview passed')
    const score={role:'TOP',kills:0,deaths:0,assists:0,items:[],gold:5000,cs:80,damage:5000}
    const game={id:'JP1_1',gamePatch:'15.1',queue:400,started:Date.now(),seconds:960,mapId:11,player:1,rival:6,win:false,
      champion:'Gnar',opponent:'Camille',...score,roster:{1:{champion:'Gnar',team:100,score},
        6:{champion:'Camille',team:200,score:{...score,kills:1}}}}
    const trend=[300,360,420,600].map((seconds,i)=>({seconds,gold:1500+i*100,cs:31+i,jungle:0,
      goldDiff:[100,40,-420,-510][i],csDiff:[0,-1,-8,-9][i]}))
    const report={trend,points:[trend[0],trend[3]],deaths:[],trades:[],
      takedowns:[{actor:6,victim:4,kind:'KILL',seconds:405}],
      events:[{kind:'HORDE',seconds:310,team:100,killer:1,assists:[]},{kind:'DRAGON',seconds:421,team:200,killer:6,assists:[]}]}
    await page.route(origin+'/api/v1/capabilities',route=>route.fulfill({json:{riot:true,deepseek:true,vector:false}}))
    await page.route(origin+'/api/v1/coach/agent/jobs',route=>{
      const {query}=route.request().postDataJSON()
      assert.equal(query.react,true)
      assert.match(query.question,/经济回落/)
      const events=[{type:'step',data:'执行 · 交叉核对'},{type:'facts',data:['交叉核对 · 第1场 · 补刀差变化 -8 刀']},
        {type:'card',data:{number:1,hero:'纳尔',patch:'16.24.1',cue:'核对装备',method:'模拟',source:'Gnar',title:'攻略',quote:'核对时间线'}},
        {type:'done',data:'核对兵线'}]
      return route.fulfill({json:{state:'done',next:events.length,events}})
    })
    const older={...game,id:'JP1_4',started:game.started-3*86400000}
    const history=[game]
    await page.route(origin+'/api/v1/riot/history',route=>route.fulfill({json:{games:history,skipped:0,snapshot:"test-snapshot"}}))
    const timelines=[]
    await page.route(origin+'/api/v1/riot/review',route=>{
      timelines.push(route.request().postDataJSON().id)
      return route.fulfill({json:report})
    })
    await page.evaluate(started=>{
      const rows=[1,2,3].map(i=>({id:'JP1_'+(i+1),started:started-i*86400000,champion:'Gnar',
        role:'TOP',queue:400,early:true,multi:0,hasTen:true,gap:-100}))
      localStorage.setItem('rm.profile.v1.sample#jp1',JSON.stringify(rows))
      const plan={champion:'Gnar',role:'TOP',queue:0,metric:'safe',baseline:1,start:started-4*86400000,results:[]}
      localStorage.setItem('rm.plan.v1.sample#jp1',JSON.stringify(plan))
      const previous={...plan,start:started-9*86400000,results:[8,7,6].map(i=>({
        id:'JP1_'+i,started:started-i*86400000,value:0,executed:true}))}
      localStorage.setItem('rm.plan.v1.sample#jp1.history',JSON.stringify([previous]))
    },game.started)
    await page.reload()
    await page.getByRole('navigation').getByText('赛后复盘').click()
    await page.getByLabel('Riot ID',{exact:true}).first().fill('Sample#JP1')
    await page.getByRole('button',{name:'复盘最近一局',exact:true}).first().click()
    await page.locator('summary').filter({hasText:'智能复盘与追问'}).click()
    await page.getByLabel(/逐步复盘/).check()
    await page.getByText('填入经济与资源核对问题 →').click()
    await page.getByRole('button',{name:/请 DeepSeek 复盘/}).click()
    await page.getByText('时间线交叉核对 · 1 条').waitFor()
    await page.getByText('第1场 · 补刀差变化 -8 刀',{exact:true}).waitFor()
    await page.getByRole('note',{name:'攻略版本提示'}).filter({hasText:'第1场 · 对局版本 15.1 与攻略版本 16.24.1 不一致'}).waitFor()
    passed('guide-version','Per-match guide version warning passed')
    passed('react','ReAct investigation with mocked queue passed')
    await page.getByRole('button',{name:'单局复盘 ↓'}).click()
    await page.locator('.recall').getByText(/下局核对 · 前 10 分钟零阵亡/).waitFor()
    await page.locator('.recall').getByText('查看依据 · 本局前 3 场').click()
    assert.equal(await page.locator('.recall details p').count(),3)
    await page.locator('.recall').getByText('加入长期练习 ＋').click()
    await page.locator('.recall').getByText('已在待练列表').waitFor()
    const audit=page.locator('.audit')
    await audit.getByText(/6:45 击杀/).waitFor()
    await audit.getByRole('button',{name:/随后 30 秒内/}).click()
    await page.locator('.review .events .list button[aria-pressed=true]').filter({hasText:'小龙'}).waitFor()
    await audit.getByRole('button',{name:'加入本段练习 ＋'}).click()
    await audit.getByRole('button',{name:'已在待练列表'}).waitFor()
    await audit.getByLabel('切换时段').selectOption('300')
    await audit.getByText(/对手本段没有击杀或助攻/).waitFor()
    passed('investigation','Investigation evidence, event navigation and practice passed')
    history.push(older)
    const nav=page.getByRole('navigation')
    await nav.getByText('个人首页').click()
    await page.getByRole('button',{name:'复盘最近一局',exact:true}).click()
    await nav.getByText('个人首页').click()
    await page.getByRole('button',{name:/打开第 2 场.*本轮待自评/}).click()
    assert.equal(await page.locator('#selected-match').inputValue(),older.id)
    await page.locator('.round').getByRole('button',{name:'已执行',exact:true}).click()
    await page.locator('.round').getByText('回看第 1 场 · 已自评').waitFor()
    await page.getByText('进入训练中心 →').click()
    await page.locator('.round').getByText('回看第 1 场 · 已自评').click()
    assert.equal(await page.locator('#selected-match').inputValue(),older.id)
    await nav.getByText('个人首页').click()
    await page.reload()
    history.reverse()
    await page.getByRole('button',{name:/打开第 2 场.*重新定位/}).click()
    await page.locator('#selected-match').waitFor()
    assert.equal(await page.locator('#selected-match').inputValue(),older.id)
    await nav.getByText('训练中心').click()
    passed('journey','Home, review, linked feedback and refresh relocation passed')
    const ratings=page.locator('.practice .ratings')
    await ratings.getByText('逐局自评 · 已执行 1 / 已评价 1 场').waitFor()
    await ratings.getByRole('group',{name:'第 2 场执行反馈'}).getByText('已执行',{exact:true}).click()
    await ratings.getByText('逐局自评 · 已执行 2 / 已评价 2 场').waitFor()
    await ratings.getByRole('group',{name:'第 3 场执行反馈'}).getByText('未执行',{exact:true}).click()
    await ratings.getByText(/自评执行率 67%/).waitFor()
    await page.getByRole('button',{name:'归档本轮并查看新建议'}).click()
    await page.getByRole('button',{name:/改练「没有信息时保留退路」/}).click()
    await page.locator('.practice > p').filter({hasText:'敌方关键位置消失时'}).waitFor()
    await nav.getByText('个人首页').click()
    await page.locator('.home .training').getByText(/敌方关键位置消失时/).waitFor()
    passed('archive','Per-match ratings, archive and alternative drill passed')
    await page.reload()
    const before=timelines.length
    history.shift()
    await page.getByRole('button',{name:/打开第 1 场.*重新定位/}).click()
    await page.getByText(/原对局不在最近列表/).waitFor()
    assert.equal(timelines.length,before)
    await page.setViewportSize({width:390,height:844})
    assert.ok(await page.locator('.home').evaluate(el=>el.scrollWidth<=el.clientWidth+1))
    passed('mobile','Missing match and mobile home passed')
    const {version}=JSON.parse(await readFile(new URL('./package.json',import.meta.url),'utf8'))
    await writeFile(evidence,JSON.stringify({version,scenarios,run:JSON.parse(process.env.RIFTMIND_BUILD||'{}').run}))
  }
} finally {
  await browser?.close()
  if (server.exitCode === null && server.pid) {
    const stopped = once(server, 'exit')
    server.kill()
    await stopped
  }
}
