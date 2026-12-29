import { shallowRef, ref, computed } from 'vue'
import seed from '../../server/src/main/resources/catalog.json'
export type Hero = (typeof seed.heroes)[number]
export type Match = (typeof seed.matches)[number]
export const catalog = shallowRef(seed)
export const lanes = ['全部', '上路', '打野', '中路', '下路', '辅助']
export const source = ref('本地数据')
export type Capabilities={riot:boolean;deepseek:boolean;localCoach?:boolean;vector:boolean}
export const capabilities=ref<Capabilities>()
export const standalone=location.protocol==='file:'
export async function checkCapabilities(){
  if(standalone)return
  try{
    const flags=await request<Capabilities>('/api/v1/capabilities')
    if([flags.riot,flags.deepseek,flags.vector].every(v=>typeof v==='boolean')) capabilities.value=flags
  } catch { /* Old servers still support the original history and review routes. */ }
}
export const version = ref('16.24.1')
export const cdn = 'https://ddragon.leagueoflegends.com/cdn/'
const byId = computed(() => new Map(catalog.value.heroes.map((h) => [h.id, h])))
export function hero(id: string) {
  return byId.value.get(id)!
}
export function norm(s: string) {
  return s.toLowerCase().replace(/[\s·'.’-]/g, '')
}
export function matches(h: Hero, s: string, exact = false) {
  const q = norm(s)
  return [h.name, h.title, h.id, ...h.aliases].some((v) => (exact ? norm(v) === q : norm(v).includes(q)))
}
export function duelWords(raw: string) {
  return raw.trim().replace(/[？?]+$/, '')
    .split(/\s*(?:怎么打|对线|对阵|打|vs\.?|对|[，,／/])\s*|\s+/i)
    .filter(Boolean)
}
export function question(raw: string) {
  const text = raw.trim().replace(/[？?]+$/, '')
  const q = text
    .replace(/^(?:对面选了|对面选|对面是|对面|怎么打|谁克制|用谁打|拿谁打|谁好打)\s*/, '')
    .replace(/\s*(?:怎么打|拿谁打|用谁打|怕谁|被谁克制)$/, '')
  return q && q !== text ? { q, pick: true } : { q: text, pick: false }
}
export function icon(id: string) {
  return cdn + version.value + '/img/champion/' + id + '.png'
}
export function art(id: string, n = 0) {
  return cdn + 'img/champion/splash/' + id + '_' + n + '.jpg'
}
export function text(s = '') {
  return s.replace(/<[^>]*>/g, ' ').replace(/\{\{[^}]*\}\}/g, '—')
}
export async function request<T>(url: string, onResponse?: (r: Response) => void): Promise<T> {
  const c = new AbortController(),
    timer = setTimeout(() => c.abort(), 6500)
  try {
    const r = await fetch(url, { signal: c.signal })
    if (!r.ok) throw Error(String(r.status))
    onResponse?.(r)
    return await r.json()
  } finally {
    clearTimeout(timer)
  }
}
export async function connect() {
  if (location.protocol === 'file:') return
  void checkCapabilities()
  source.value = '正在连接'
  try {
    let backend = '本地服务'
    const data = await request<typeof seed>('/api/v1/catalog', (r) => {
      if (r.headers.get('X-RiftMind-Source') === 'mysql') backend = 'MySQL'
    })
    if (!data.heroes?.length || !data.matches?.length || !data.labels) throw Error()
    catalog.value = data
    source.value = backend
  } catch {
    source.value = '离线副本'
  }
}
export async function patch() {
  try {
    const [v] = await request<string[]>(cdn + '../api/versions.json')
    if (/^\d+\.\d+\.\d+$/.test(v)) version.value = v
  } catch {
    /* Use the bundled version. */
  }
}
