import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { once } from 'node:events'
import { chromium } from 'playwright'

const ops = process.argv.includes('--ops')
const password = randomBytes(24).toString('hex')
const server = spawn('java', ['-jar', 'target/riftmind-6.2.0.jar', '--server.port=0', ...(ops ? ['--spring.profiles.active=ops'] : [])], {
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
} finally {
  await browser?.close()
  if (server.exitCode === null && server.pid) {
    const stopped = once(server, 'exit')
    server.kill()
    await stopped
  }
}
