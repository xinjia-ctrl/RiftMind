import test from 'node:test'
import assert from 'node:assert/strict'
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { InMemoryTransport } from '@modelcontextprotocol/sdk/inMemory.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { fileURLToPath } from 'node:url'
import { createServer } from './server.mjs'

async function fixture(t, request, token) {
  const client = new Client({ name: 'riftmind-test', version: '1' })
  t.after(() => client.close())
  if (request) {
    const [local, remote] = InMemoryTransport.createLinkedPair()
    await createServer(request, token).connect(remote)
    await client.connect(local)
  } else {
    await client.connect(new StdioClientTransport({
      command: process.execPath, args: [fileURLToPath(new URL('./stdio.mjs', import.meta.url))]
    }))
  }
  return { client, call: (name, args) => client.callTool({ name, arguments: args }) }
}

test('stdio handshake, discovery and validation without backend', async t => {
  const { client, call } = await fixture(t)
  const { tools } = await client.listTools()
  assert.deepEqual(tools.map(x => x.name).sort(), ['ask_timeline','recent_matches','search_knowledge'])
  assert.ok(tools.every(x => x.annotations.readOnlyHint))
  for (const [name, args] of [
    ['search_knowledge', { query: ' ', limit: 20 }],
    ['recent_matches', { riotId: 'x#y', queue: 99 }],
    ['ask_timeline', { matchRef: '00000000-0000-4000-8000-000000000000', question: '首次阵亡' }]
  ]) assert.equal((await call(name, args)).isError, true)
})

test('filtered history, independent anchors, no model or arbitrary arguments', async t => {
  const calls = []
  const { call } = await fixture(t, async (url, opts) => {
    const body = JSON.parse(opts.body)
    calls.push(body)
    if (url.endsWith('/riot/history')) return Response.json({
      snapshot: 'private', skipped: 0, games: [
        { mapId: 12 }, { mapId: 11, player: 2, champion: 'Gnar', roster: 'private', id: 'private' }
      ]
    })
    return Response.json({ anchor: { topic: '先锋', ordinal: 1 }, facts: ['16:01'], model: 'private' })
  })
  const history = await call('recent_matches', { riotId: 'test#JP1' })
  assert.equal(history.structuredContent.games[0].matchRef, null)
  assert.doesNotMatch(JSON.stringify(history), /private|test#JP1/)
  const { matchRef } = history.structuredContent.games[1]
  const ask = args => call('ask_timeline', { matchRef, question: '先锋', ...args })
  assert.equal((await ask({ cloud: true })).isError, true)
  assert.equal(calls.length, 1)
  const first = await ask()
  assert.doesNotMatch(JSON.stringify(first), /private/)
  await ask({ matchRef: first.structuredContent.followUpRef, question: '如果当时不去呢？' })
  await ask()
  assert.deepEqual(calls[0], { riotId: 'test#JP1', queue: 0 })
  assert.deepEqual(calls[1], { snapshot: 'private', number: 2, question: '先锋', cloud: false })
  assert.deepEqual(calls[2].previous, { topic: '先锋', ordinal: 1 })
  assert.deepEqual(calls[3], calls[1])
})

test('encoded query, result limit and safe failures', async t => {
  let count = 0
  const { call } = await fixture(t, async (url, opts) => {
    assert.equal(opts.redirect, 'error')
    assert.deepEqual([...new URL(url).searchParams], [['q','纳尔&patch=x']])
    if (count++) return new Response('private', { status: 429 })
    return Response.json({ hits: [{id:'a'}, {id:'b'}], ranks: {a:{keyword:1}} })
  })
  const search = () => call('search_knowledge', { query: '纳尔&patch=x', limit: 1 })
  assert.deepEqual((await search()).structuredContent.hits, [{id:'a', rank:{keyword:1}}])
  const error = await search()
  assert.equal(error.isError, true)
  assert.match(error.content[0].text, /429/)
  assert.doesNotMatch(JSON.stringify(error), /private/)
})

test('local credential stays in the request header', async t => {
  const token = 'local-test-credential-only'
  let headers
  const { call } = await fixture(t, async (_, options) => {
    headers = options.headers
    return new Response(null, { status: 401 })
  }, token)
  const result = await call('search_knowledge', { query: '纳尔' })
  assert.equal(headers.Authorization, 'Basic ' + Buffer.from('riftmind:' + token).toString('base64'))
  assert.equal(result.isError, true)
  assert.ok(!JSON.stringify(result).includes(token))
})
