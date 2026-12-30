<script setup lang="ts">
import {personal,username,saveIssue,saving,flush,logout,usage,remoteChange,checkMessage,checkUpdates,loadLatest} from './account.ts'
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import {
  hero,
  catalog,
  capabilities,
  standalone,
  source,
  connect,
  patch,
  question,
  duelWords,
  matches,
  lanes,
  icon,
  cdn,
  type Match,
} from './data'
import Advice from './Advice.vue'
import BattleCard from './BattleCard.vue'
import History from './History.vue'
import Demo from './Demo.vue'
import Coach from './Coach.vue'
import Knowledge from './Knowledge.vue'
import Draft from './Draft.vue'
import Pool from './Pool.vue'
import { pool, member, poolError, focuses } from './pool'
import Details from './Details.vue'
const pages = ['英雄图鉴', '对线攻略', '我的收藏', '英雄池', '排位选人', '知识库', '对线教练', '赛后复盘', '个人首页', '训练中心']
const mainPages = [{id:8,name:'个人首页'},{id:7,name:'赛后复盘'},{id:9,name:'训练中心'},{id:6,name:'赛前准备'}]
const currentPage = computed(()=>view.value<=6?6:view.value===10?8:view.value)
const view = ref(8),
  lane = ref(0),
  query = ref(''),
  only = ref(false),
  ally = ref(''),
  enemy = ref('')
const search = ref<HTMLInputElement>(),
  panel = ref<HTMLDialogElement>(),
  chosen = ref(''),
  duel = ref<Match>(),
  brief = ref<{ ally: string; enemy: string }>()
const saved = ref(new Set<string>()),
  saveError = ref(false)
try {
  saved.value = new Set(JSON.parse(personal().getItem('rm.saved') || '[]'))
} catch {}
function toggle(id: string) {
  if (saved.value.has(id)) saved.value.delete(id)
  else saved.value.add(id)
  try {
    personal().setItem('rm.saved', JSON.stringify([...saved.value]))
  } catch {
    saveError.value = true
  }
}
const q = computed(() => question(query.value))
const heroes = computed(() =>
  catalog.value.heroes.filter(
    (h) =>
      (!lane.value || h.roles.includes(String(lane.value))) &&
      (!only.value || opponents(h.id).length) &&
      (view.value !== 2 || saved.value.has(h.id)) &&
      matches(h, q.value.q),
  ),
)
const found = computed(() =>
  q.value.q
    ? heroes.value.length === 1
      ? heroes.value[0]
      : heroes.value.find((h) => matches(h, q.value.q, true))
    : undefined,
)
const editorUrl = computed(() => {
  const url = new URL('/admin.html', import.meta.env.DEV ? 'http://127.0.0.1:8098' : location.origin)
  if (found.value) url.searchParams.set('hero',found.value.id)
  return url.href
})
const ids = computed(() => [...new Set(catalog.value.matches.flatMap((m) => [m.ally,m.enemy]))])
const opponents = (id: string) => catalog.value.matches.filter((m) => m.ally === id).map((m) => m.enemy)
const terms = computed(() => duelWords(query.value))
const directDuel = computed(() => view.value === 0 && terms.value.length === 2 &&
  terms.value.every((word) => catalog.value.heroes.some((h) => matches(h, word, true))))
const results = computed(() => {
  const words = terms.value
  return catalog.value.matches.filter(
    (m) =>
      (!ally.value || m.ally === ally.value) &&
      (!enemy.value || m.enemy === enemy.value) &&
      (!words.length ||
        (words.length === 1
          ? [m.ally, m.enemy].some((k) => matches(hero(k), words[0]))
          : words.length === 2 && matches(hero(m.ally), words[0]) && matches(hero(m.enemy), words[1]))),
  )
})
const demoIndex=ref(0)
function openDemo(index:number) {
  demoIndex.value=index
  reset(10)
}
function reset(i: number) {
  panel.value?.close()
  if(location.hash==='#demo' && i!==10 && location.protocol!=='file:') history.replaceState(null,'',location.pathname+location.search)
  view.value = i
  lane.value = 0
  query.value = ally.value = enemy.value = ''
  only.value = false
  window.scrollTo(0, 0)
}
function swap() {
  ;[ally.value, enemy.value] = [enemy.value, ally.value]
}
function select(e: Event) {
  return (e.target as HTMLSelectElement).value
}
async function show() {
  await nextTick()
  const p = panel.value!
  if (!p.open) p.showModal()
  p.scrollTop = 0
}
const initialTab = ref(0)
function detail(id: string, tab = 0) {
  initialTab.value = tab
  chosen.value = id
  duel.value = undefined
  show()
}
function battle(a: string, b?: string) {
  const m = catalog.value.matches.find((m) => m.ally === a && (!b || m.enemy === b))
  if (m) {
    chosen.value = ''
    duel.value = m
    show()
  }
}
function briefing(ally: string, enemy: string) {
  brief.value = { ally, enemy }
  show()
}
function shortcut(e: KeyboardEvent) {
  if (search.value && e.key === '/' && !panel.value?.open && e.target !== search.value && !(e.target instanceof HTMLTextAreaElement)) {
    e.preventDefault()
    search.value?.focus()
  }
}
onMounted(() => {
  const initial = new URLSearchParams(location.search).get('hero')
  if (location.hash === '#demo') view.value=10
  if (initial) { view.value = 0; query.value = initial }
  connect()
  if (location.protocol !== 'file:' && view.value!==10) patch()
  document.addEventListener('keydown', shortcut)
})
onUnmounted(() => document.removeEventListener('keydown', shortcut))
function clearSelection() {
  brief.value = undefined
  chosen.value = ''
  duel.value = undefined
}
</script>
<template>
  <div v-if="username" class="identity">
    <div class="wrap">
      <strong>{{username}}</strong>
      <span role="status" :class="{failed:saveIssue}">{{saveIssue || (saving ? '正在保存…' : '已保存到账号')}}</span>
      <span v-if="usage" title="按外部请求次数计算，每日 UTC 零点重置">今日已用 · Riot {{usage.riotUsed}}/{{usage.riotLimit}} · DeepSeek {{usage.deepseekUsed}}/{{usage.deepseekLimit}}</span>
      <span v-if="checkMessage" role="status">{{checkMessage}}</span>
      <button v-if="remoteChange && !saveIssue && !saving" @click="loadLatest()">载入其他设备的更新</button>
      <button v-else @click="checkUpdates(true)">检查同步</button>
      <button v-if="saveIssue" @click="flush()">重试保存</button>
      <button @click="logout()">退出登录</button>
    </div>
  </div>
  <header>
    <div class="wrap bar">
      <button class="logo" @click="reset(8)">RiftMind</button>
      <nav aria-label="主导航">
        <button v-for="page in mainPages" :key="page.id" :class="{ active:currentPage===page.id }"
          :aria-current="currentPage===page.id?'page':undefined" @click="reset(page.id)">{{page.name}}</button>
      </nav>
      <details id="status" :class="{ live: source === '本地服务' || source === 'MySQL' }">
        <summary>{{poolError?'英雄池未保存':saveError?'收藏仅本次有效':view===10?'演示模式':standalone?'离线版':source}} · v7.4</summary>
        <div class="service-info">
          <b>当前配置</b>
          <p>攻略数据　{{source}}</p>
          <a v-if="!standalone" :href="editorUrl+'#patch'" target="_blank" rel="noopener">补丁差异与复核清单 ↗</a>
          <template v-if="capabilities">
            <p>Riot 战绩　{{capabilities.riot?'已配置':'未配置'}}</p>
            <p>DeepSeek　{{capabilities.deepseek?'已配置':'未配置'}}</p>
            <p>知识检索　{{capabilities.vector?'已配置向量检索':'关键词检索'}}</p>
            <small>这里只检查配置。查询成功后才能确认连接或密钥有效。</small>
          </template>
          <small v-else>{{standalone?'可体验三场模拟对局。复盘真实比赛请运行 riot.command。':'暂未读取到服务配置。'}}</small>
        </div>
      </details>
    </div>
  </header>
  <main class="wrap">
    <div class="preparation" v-if="view<=6" role="group" aria-label="赛前工具">
      <button v-for="i in [6,4,3,0,1,5,2]" :key="i" :aria-pressed="view===i" @click="reset(i)">{{pages[i]}}</button>
      <a v-if="source === 'MySQL'" class="editor-link" :href="editorUrl" target="_blank" rel="noopener">攻略编辑 ↗</a>
    </div>
    <Demo v-if="view===10" :initial="demoIndex" @exit="reset(8)" />
    <section v-if="view !== 8 && view!==10" class="heading">
      <h1>{{ pages[directDuel ? 1 : view] }}</h1>
      <span id="count" v-if="view < 4">{{ view === 1 || directDuel ? results.length + ' 篇' : (view === 3 ? pool.members.length : heroes.length) + ' 位英雄' }}</span>
      <label v-if="view < 6" class="search"
        ><svg width="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
          <circle cx="10" cy="10" r="7" />
          <path d="m15 15 6 6" />
        </svg>
        <input
          ref="search"
          type="search"
          :maxlength="view === 5 ? 120 : undefined"
          v-model="query"
          :aria-label="view === 5 ? '搜索攻略，如盲僧怎么防抓' : view === 4 ? '搜索对手或已选禁英雄' : view === 3 ? '搜索并添加英雄' : '搜索英雄'"
          :placeholder="view === 1 ? '搜对局，如 鳄鱼打盖伦' : view === 5 ? '搜索攻略，如盲僧怎么防抓' : view === 4 ? '搜索对手或已选禁英雄' : view === 3 ? '搜索并添加英雄，如青钢影' : '搜英雄、谁克制蒙多、纳尔打青钢影'"
        /><kbd>/</kbd></label
      >
    </section>
    <History @demo="openDemo" :home="view === 8" @navigate="reset" :visible="view === 7" :training="view===9" @brief="briefing" />
    <Coach v-show="view === 6" @detail="detail" @battle="battle" />
    <Knowledge v-if="view === 5" :query="query" @ask="query = $event" @detail="detail" @battle="battle" />
    <Draft v-else-if="view === 4" :query="query" @clear="query = ''" @edit="reset(3)" @detail="detail" @battle="battle" />
    <Pool v-else-if="view === 3" :query="query" :favorites="saved" @clear="query = ''" @detail="detail" @battle="battle" />
    <template v-else-if="view === 1 || directDuel">
      <div v-if="directDuel" class="filters">
        <button @click="query = terms.slice().reverse().join('打')">⇄ 换边</button>
        <button @click="reset(0)">返回图鉴</button>
      </div>
      <div v-else class="filters">
        <div class="duel-filter">
          <select v-model="ally" aria-label="我方英雄">
            <option value="">我方英雄</option>
            <option v-for="id in ids" :key="id" :value="id">{{ hero(id).name }}</option>
          </select>
          <button @click="swap" aria-label="交换双方">⇄</button>
          <select v-model="enemy" aria-label="对方英雄">
            <option value="">对方英雄</option>
            <option v-for="id in ids" :key="id" :value="id">{{ hero(id).name }}</option>
          </select>
          <button @click="reset(1)">重置</button>
        </div>
      </div>
      <div id="cards" class="duels">
        <button
          v-for="m in results"
          :key="m.ally + m.enemy"
          class="duel"
          @click="battle(m.ally, m.enemy)"
        >
          <span class="side"><img :src="icon(m.ally)" alt="" />{{ hero(m.ally).name }}</span
          ><i>VS</i><span class="side"><img :src="icon(m.enemy)" alt="" />{{ hero(m.enemy).name }}</span
          ><span class="tactic">{{ m.title }}</span
          ><span class="arrow">→</span>
        </button>
        <div v-if="!results.length" class="empty">
          这组对局暂未收录。<button @click="reset(1)">查看全部</button>
        </div>
      </div>
    </template>
    <template v-else-if="view < 6">
      <div class="filters">
        <button v-for="(l, i) in lanes" :key="i" :class="{ active: i === lane }" @click="lane = i">
          {{ l }}
        </button>
        <button :class="{ active: only }" @click="only = !only">
          {{ only ? '✓ ' : '' }}有对线攻略
        </button>
      </div>
      <div id="cards">
        <Advice
          v-if="found"
          :h="found"
          :pick="q.pick"
          :favorites="saved"
          @detail="detail"
          @battle="battle"
        />
        <article class="tile" v-for="h in heroes" :key="h.id">
          <button class="portrait" @click="detail(h.id)">
            <span class="mono" aria-hidden="true">{{ h.id[0] }}</span
            ><img
              loading="lazy"
              :src="cdn + 'img/champion/loading/' + h.id + '_0.jpg'"
              alt=""
              @error="($event.target as HTMLImageElement).style.display = 'none'"
            /><b>{{ h.name }}</b
            ><small>{{ h.title }}</small>
          </button>
          <button
            class="star"
            :class="{ saved: saved.has(h.id) }"
            :aria-label="(saved.has(h.id) ? '取消收藏' : '收藏') + h.name"
            :aria-pressed="saved.has(h.id)"
            @click="toggle(h.id)"
          >
            {{ saved.has(h.id) ? '★' : '☆' }}
          </button>
        </article>
        <div class="empty" v-if="!heroes.length">
          {{ view === 2 && !saved.size ? '点击星标收藏英雄。' : '未找到英雄。' }}
          <button @click="reset(0)">全部英雄</button>
        </div>
      </div>
    </template>
  </main>
  <dialog
    ref="panel"
    @click.self="panel?.close()"
    @close="clearSelection"
    aria-label="攻略详情"
  >
    <button class="close" @click="panel?.close()" aria-label="关闭">×</button>
    <Details
      v-if="chosen"
      :key="chosen"
      :h="hero(chosen)"
      :initial-tab="initialTab"
      :favorites="saved"
      @detail="detail"
      @battle="battle"
    />
    <BattleCard v-if="brief" v-bind="brief" :from-duel="!!duel" @back="brief = undefined; show()" />
    <div class="body" v-else-if="duel">
      <div class="eyebrow">对线攻略</div>
      <h2>{{ hero(duel.ally).name }} vs {{ hero(duel.enemy).name }}</h2>
      <div class="pick">
        <select aria-label="我方英雄" :value="duel.ally" @change="battle(select($event))">
          <option v-for="id in ids.filter((id) => opponents(id).length)" :value="id" :key="id">{{ hero(id).name }}</option>
        </select>
        <button :disabled="!opponents(duel.enemy).includes(duel.ally)" aria-label="切换对方视角" @click="battle(duel.enemy, duel.ally)">⇄</button>
        <select aria-label="对方英雄" :value="duel.enemy" @change="battle(duel.ally, select($event))">
          <option v-for="id in opponents(duel.ally)" :value="id" :key="id">{{ hero(id).name }}</option>
        </select>
      </div>
      <button class="btn primary" @click="briefing(duel.ally,duel.enemy)">查看本局作战卡 →</button>
      <div class="note">左侧为我方，点 ⇄ 换边。以下假设发育接近、打野未介入。</div>
      <p class="personal" v-if="member(duel.ally)?.note">我的提醒 · {{ member(duel.ally)?.note }}</p>
      <h3>{{ duel.title }}</h3>
      <div v-for="(s, i) in duel.steps" :key="i" class="step" :class="{ highlight: member(duel.ally) && pool.focus === i }">
        <b>{{ focuses[i] }}</b>
        <p>{{ s }}</p>
      </div>
      <div class="row">
        <button class="btn primary" @click="detail(duel.ally)">我方打法</button
        ><button class="btn" @click="detail(duel.enemy)">对手打法</button
        ><button class="btn" @click="view === 1 ? panel?.close() : reset(1)">对线目录</button>
      </div>
    </div>
  </dialog>
  <footer class="wrap">
    RiftMind · 峡谷智库　｜　位置与打法为经验建议，技能以游戏客户端为准。
    <p>
      RiftMind isn’t endorsed by Riot Games and doesn’t reflect the views or opinions of Riot Games or
      anyone officially involved in producing or managing League of Legends. League of Legends and Riot
      Games are trademarks or registered trademarks of Riot Games, Inc.
    </p>
  </footer>
</template>
