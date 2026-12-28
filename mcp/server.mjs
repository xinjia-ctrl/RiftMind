import { randomUUID } from 'node:crypto'
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { z } from 'zod'

class ToolError extends Error {}

export function createServer(request = fetch, token = process.env.RIFTMIND_LOCAL_TOKEN) {
  const server = new McpServer({ name: 'riftmind', version: '5.5.0' })
  // Immutable references keep concurrent conversation branches independent.
  const refs = new Map()
  function remember(value) {
    const id = randomUUID()
    if (refs.size >= 100) refs.delete(refs.keys().next().value)
    refs.set(id, value)
    return id
  }

  async function api(path, body, signal) {
    const response = await request('http://127.0.0.1:8098/api/v1/' + path, {
      method: body ? 'POST' : 'GET', redirect: 'error',
      signal: AbortSignal.any([signal, AbortSignal.timeout(30000)]),
      headers: {
        ...(body && { 'Content-Type': 'application/json' }),
        ...(token && { Authorization: 'Basic ' + Buffer.from('riftmind:' + token).toString('base64') })
      },
      ...(body && { body: JSON.stringify(body) })
    })
    if (!response.ok) {
      const reason = {
        400: '请检查查询参数', 401: '请检查本机访问口令', 404: '未找到记录', 429: '请求受限，请稍后重试',
        503: '请检查本地服务及 Riot 配置'
      }[response.status] ?? '本地接口暂不可用'
      throw new ToolError(reason + ' (HTTP ' + response.status + ')')
    }
    return response.json()
  }

  function tool(name, description, inputSchema, execute) {
    server.registerTool(name, {
      description, inputSchema: z.strictObject(inputSchema),
      annotations: { readOnlyHint: true, openWorldHint: name !== 'search_knowledge' }
    }, async (args, { signal }) => {
      try {
        const result = await execute(args, signal)
        return { content: [{ type: 'text', text: JSON.stringify(result) }], structuredContent: result }
      } catch (error) {
        const text = error instanceof ToolError ? error.message
          : error.name === 'TimeoutError' ? '查询超时，请稍后重试。'
          : '无法读取本地接口，请检查 RiftMind 是否已在 8098 端口启动。'
        return { isError: true, content: [{ type: 'text', text }] }
      }
    })
  }

  tool('search_knowledge', '检索英雄对线、出装和战术攻略。返回版本、检索模式及来源。', {
    query: z.string().trim().min(1).max(120),
    limit: z.number().int().min(1).max(5).default(3)
  }, async ({ query, limit }, signal) => {
    const { patch, mode, hits, ranks } = await api('knowledge?' + new URLSearchParams({ q: query }), null, signal)
    return { patch, mode, hits: hits.slice(0, limit).map(doc => ({ ...doc, rank: ranks?.[doc.id] })) }
  })

  tool('recent_matches', '查询日服最近至多五场。仅使用用户提供的游戏名#标签。峡谷场次返回 matchRef 供追问。', {
    riotId: z.string().trim().regex(/^[^#\x00-\x1f]{1,64}#[^#\x00-\x1f]{1,64}$/),
    queue: z.union([z.literal(0), z.literal(420), z.literal(440)]).default(0).describe('0 全部，420 单双排，440 灵活组排')
  }, async ({ riotId, queue }, signal) => {
    const { snapshot, games, skipped } = await api('riot/history', { riotId, queue }, signal)
    if (!snapshot) throw new ToolError('缺少战绩快照，请重新查询。')
    return { skipped, games: games.map((game, i) => {
      const { champion, opponent, role, win, kills, deaths, assists, cs, started, seconds, queue } = game
      const number = i + 1
      const matchRef = game.mapId === 11 && game.player >= 1 && game.player <= 10
        ? remember({ snapshot, number }) : null
      return { number, matchRef, champion, opponent, role, win, kills, deaths, assists, cs, started, seconds, queue }
    }) }
  })

  tool('ask_timeline', '用 recent_matches 的 matchRef 查补刀、经济、阵亡或资源事件。连续追问如“如果当时不去呢？”请改用上一轮返回的 followUpRef 作为 matchRef。', {
    matchRef: z.uuid(), question: z.string().trim().min(1).max(120)
  }, async ({ matchRef, question }, signal) => {
    const ref = refs.get(matchRef)
    if (!ref) throw new ToolError('场次引用无效或已过期，请重新调用 recent_matches。')
    const { anchor, title, facts, advice, choices } = await api('coach/follow-up', {
      ...ref, question, cloud: false
    }, signal)
    const followUpRef = anchor ? remember({ ...ref, previous: anchor }) : matchRef
    return { number: ref.number, title, facts, advice, choices, followUpRef }
  })
  return server
}
