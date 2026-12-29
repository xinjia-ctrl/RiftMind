import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { once } from 'node:events'
import { chromium } from 'playwright'

const ops = process.argv.includes('--ops')
const password = randomBytes(24).toString('hex')
const server = spawn('java', ['-jar', 'target/riftmind-6.6.0.jar', '--server.port=0', ...(ops ? ['--spring.profiles.active=ops'] : [])], {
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
  console.log('Browser authentication and training persistence passed')
  if (!ops) {
    const score={role:'TOP',kills:0,deaths:0,assists:0,items:[],gold:5000,cs:80,damage:5000}
    const game={id:'JP1_1',queue:400,started:Date.now(),seconds:960,mapId:11,player:1,rival:6,win:false,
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
        {type:'done',data:'核对兵线'}]
      return route.fulfill({json:{state:'done',next:events.length,events}})
    })
    await page.route(origin+'/api/v1/riot/history',route=>route.fulfill({json:{games:[game],skipped:0,snapshot:"test-snapshot"}}))
    await page.route(origin+'/api/v1/riot/review',route=>route.fulfill({json:report}))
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
    console.log('ReAct investigation with mocked queue passed')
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
    console.log('Investigation evidence, event navigation and practice passed')
    await page.getByRole('navigation').getByText('训练中心').click()
    const ratings=page.locator('.practice .ratings')
    for(const i of [1,2]){
      await ratings.getByRole('group',{name:'第 '+i+' 场执行反馈'}).getByText('已执行',{exact:true}).click()
      await ratings.getByText('逐局自评 · 已执行 '+i+' / 已评价 '+i+' 场').waitFor()
    }
    await ratings.getByRole('group',{name:'第 3 场执行反馈'}).getByText('未执行',{exact:true}).click()
    await ratings.getByText(/自评执行率 67%/).waitFor()
    await page.getByRole('button',{name:'归档本轮并查看新建议'}).click()
    await page.getByRole('button',{name:/改练「没有信息时保留退路」/}).click()
    await page.locator('.practice > p').filter({hasText:'敌方关键位置消失时'}).waitFor()
    console.log('Per-match ratings, archive and alternative drill passed')
  }
} finally {
  await browser?.close()
  if (server.exitCode === null && server.pid) {
    const stopped = once(server, 'exit')
    server.kill()
    await stopped
  }
}
