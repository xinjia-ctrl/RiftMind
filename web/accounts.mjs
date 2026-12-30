import assert from 'node:assert/strict'
import {randomBytes} from 'node:crypto'
import {mkdtemp,rm,readFile,readdir,writeFile} from 'node:fs/promises'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {chromium} from 'playwright'
import {spawn} from 'node:child_process'
import {once} from 'node:events'

const root=await mkdtemp(join(tmpdir(),'riftmind-users-'))
const invite=randomBytes(16).toString('hex')
const password=randomBytes(16).toString('hex')
const server=spawn('java',['-jar','target/riftmind-7.2.0.jar','--server.port=0','--spring.profiles.active=accounts'],{
  cwd:'../server',stdio:['ignore','pipe','inherit'],
  env:{PATH:process.env.PATH,JAVA_HOME:process.env.JAVA_HOME,RIFTMIND_ACCOUNTS_DIR:root,RIFTMIND_SIGNUP_CODE:invite}
})
let browser
try {
  const origin=await new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(Error('Server startup timeout')),45000)
    let log=''
    server.stdout.on('data',chunk=>{
      log+=chunk
      const match=log.match(/Tomcat started on port (\d+)/)
      if(match){clearTimeout(timer);resolve('http://127.0.0.1:'+match[1])}
    })
    server.once('exit',()=>{clearTimeout(timer);reject(Error(log))})
    server.once('error',err=>{clearTimeout(timer);reject(err)})
  })
  browser=await chromium.launch(process.platform==='darwin'?{channel:'chrome'}:{})
  const context=await browser.newContext()
  context.setDefaultTimeout(8000)
  await context.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort())
  const page=await context.newPage()
  page.on('pageerror',e=>console.error(e.message))
  await page.goto(origin)
  assert.equal((await fetch(origin+'/api/v1/catalog')).status,401)
  const goal='纳尔留跳躲钩索'
  const riot='Same#JP1'
  async function enter(name,register){
    if(register)await page.getByText('使用邀请码注册').click()
    await page.getByLabel('用户名').fill(name)
    await page.getByLabel('密码').fill(password)
    if(register)await page.getByLabel('邀请码').fill(invite)
    await page.getByRole('button',{name:register?'注册并登录':'登录',exact:true}).click()
    await page.locator('.identity strong').getByText(name).waitFor()
  }
  async function exit(){
    await page.getByRole('button',{name:'退出登录'}).click()
    await page.getByLabel('用户名').waitFor()
  }
  async function training(){
    await page.getByRole('navigation').getByText('训练中心').click()
    await page.getByLabel('Riot ID',{exact:true}).fill(riot)
    await page.locator('summary').filter({hasText:'待练目标与手动打卡'}).click()
    await page.locator('.history .training summary').first().click()
  }
  function backup(operation,expected,payload){
    return page.evaluate(async body=>{
      const result=await fetch('/api/v1/training/backup',{method:'POST',
        headers:{'Content-Type':'application/json','X-RiftMind-Training':'1'},body:JSON.stringify(body)})
      return result.ok?result.json():result.status
    },{account:riot,operation,expected,payload,owner:'alice'})
  }
  await enter('alice',true)
  await training()
  const other = await browser.newContext()
  other.setDefaultTimeout(10000)
  await other.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort())
  const device=await other.newPage()
  await device.goto(origin)
  await device.getByLabel('用户名').fill('alice')
  await device.getByLabel('密码').fill(password)
  await device.getByRole('button',{name:'登录',exact:true}).click()
  await device.getByText('今日已用',{exact:false}).waitFor()
  const stale=await context.newPage()
  await stale.goto(origin)
  await stale.locator('.identity').waitFor()
  await page.locator('.history .training').getByLabel('训练英雄').selectOption('Gnar')
  await page.locator('.history .training').getByLabel('下局目标').fill(goal)
  const saved=page.waitForResponse(r=>r.url()===origin+'/account/state'&&r.status()===204)
  await page.getByRole('button',{name:'记录目标',exact:true}).click()
  const nonce=(await saved).request().headers()['x-riftmind-session']
  assert.ok(nonce)
  async function preference(tab){
    await tab.getByRole('button',{name:'读取本机画像'}).click()
    await tab.locator('.preferences summary').click()
    return tab.getByLabel('复盘练习偏好')
  }
  const choice=await preference(page)
  const synced=page.waitForResponse(r=>r.url()===origin+'/account/state'&&r.status()===204)
  await choice.selectOption('ready')
  await synced
  await device.getByText('检查同步').click()
  device.once('dialog',dialog=>dialog.accept())
  await device.getByText('载入其他设备的更新').click()
  await device.getByRole('navigation').getByText('训练中心').click()
  await device.getByLabel('Riot ID',{exact:true}).fill(riot)
  await device.locator('summary').filter({hasText:'待练目标与手动打卡'}).click()
  await device.locator('.history .training summary').first().click()
  await device.locator('.history .training').getByText(goal,{exact:true}).waitFor()
  assert.equal(await (await preference(device)).inputValue(),'ready')
  await other.close()
  assert.equal(await stale.evaluate(async()=> (await fetch('/account/state',{method:'POST',
    headers:{'X-Revision':'0','Content-Type':'application/json'},body:'{}'})).status),409)
  const payload=JSON.stringify({rows:[{id:'private-sample'}],history:[]})
  const a=await backup('save','0',payload)
  assert.equal(a.payload,payload)
  assert.equal(await page.evaluate(()=>localStorage.length),0)
  await exit()
  await stale.getByLabel('用户名').waitFor()
  await enter('bob',true)
  await training()
  assert.equal(await (await preference(page)).inputValue(),'auto')
  assert.equal(await page.getByText(goal,{exact:true}).count(),0)
  assert.equal((await backup('read')).version,'0')
  assert.equal(await backup('save',a.version,payload),409)
  const b=await backup('save','0',JSON.stringify({rows:[{id:'other'}],history:[]}))
  assert.ok(b.version && b.version!==a.version)
  assert.equal(await backup('delete',a.version),409)
  assert.deepEqual(await backup('read'),b)
  assert.equal((await context.request.post(origin+'/account/state',{headers:{Origin:origin,
    'X-RiftMind-Session':nonce,'X-Revision':'0'},data:{}})).status(),401)
  assert.equal(await page.evaluate(async()=> (await fetch('/api/v1/background')).status),403)
  await exit()
  await page.getByLabel('用户名').fill('alice')
  await page.getByLabel('密码').fill('not-the-right-password')
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.getByText('用户名或密码不正确。').waitFor()
  await enter('alice',false)
  await training()
  await page.locator('.history .training').getByText(goal,{exact:true}).waitFor()
  assert.deepEqual(await backup('read'),a)
  // Use real account persistence, but never send a paid model request.
  const scenarios=[]
  let submitted=0,reads=0,jobId
  const game={id:'JP1_1',queue:400,started:Date.now(),seconds:960,mapId:11,player:1,rival:6,win:false,
    champion:'Gnar',opponent:'Camille',role:'TOP',kills:0,deaths:0,assists:0,items:[],gold:5000,cs:80,damage:5000,roster:{}}
  await page.route(origin+'/api/v1/capabilities',route=>route.fulfill({json:{riot:true,deepseek:true}}))
  await page.route(origin+'/api/v1/riot/history',route=>route.fulfill({json:{games:[game],skipped:0,snapshot:'snapshot'}}))
  await page.route(origin+'/api/v1/riot/review',route=>route.fulfill({status:404}))
  const jobs=origin+'/api/v1/coach/agent/jobs'
  await page.route(jobs,route=>{
    submitted++
    jobId=route.request().postDataJSON().id
    return route.fulfill({json:{state:'running',next:0,events:[]}})
  })
  await page.route(jobs+'/read',route=>{
    if(game.id==='JP1_1')return route.fulfill({json:{state:'running',next:0,events:[]}})
    assert.equal(route.request().postDataJSON().id,jobId)
    reads++
    const events=[{type:'facts',data:['旧战绩不应挂接']},{type:'done',data:'原批次结论'}]
    return route.fulfill({json:{state:'done',next:2,events}})
  })
  async function review(){
    await page.reload()
    await page.getByRole('navigation').getByText('赛后复盘').click()
    await page.getByLabel('Riot ID',{exact:true}).first().fill(riot)
    await page.getByRole('button',{name:'复盘最近一局',exact:true}).first().click()
    await page.locator('summary').filter({hasText:'智能复盘与追问'}).click()
  }
  await review()
  await page.getByLabel('战绩复盘问题').fill('检查对局')
  const stored=page.waitForResponse(r=>r.url()===origin+'/account/state'&&r.status()===204&&r.request().postData().includes('rm.job.v2.'))
  await page.getByRole('button',{name:/请 DeepSeek 复盘/}).click()
  await stored
  await page.getByRole('button',{name:'停止等待'}).click()
  game.id='JP1_2'
  await review()
  await page.getByText(/战绩或顺序已变化/).waitFor()
  await page.getByRole('button',{name:'恢复原任务'}).click()
  await page.locator('.agent .answer').filter({hasText:'原批次结论'}).waitFor()
  assert.equal(await page.getByText(/旧战绩不应挂接/).count(),0)
  assert.deepEqual([submitted,reads],[1,1])
  scenarios.push('account-recovery')
  console.log('Account receipt survived reload and match change without resubmission')
  for(const file of await readdir(root)) {
    const bytes=await readFile(join(root,file))
    for(const secret of [goal,riot.toLowerCase(),'private-sample',password]) assert.equal(bytes.includes(secret),false)
  }
  scenarios.push('workspace-sync','account-isolation')
  console.log('Encrypted workspace and cross-device update passed')
  console.log('Account login, stale tabs, backup ownership and training persistence passed')
  const {version}=JSON.parse(await readFile(new URL('./package.json',import.meta.url),'utf8'))
  await writeFile(new URL('../server/target/account-checks.json',import.meta.url),JSON.stringify({
    version,run:JSON.parse(process.env.RIFTMIND_BUILD||'{}').run,scenarios
  }))
} finally {
  await browser?.close()
  if(server.pid && server.exitCode===null){
    const stopped=once(server,'exit')
    server.kill()
    await stopped
  }
  await rm(root,{recursive:true,force:true})
}
