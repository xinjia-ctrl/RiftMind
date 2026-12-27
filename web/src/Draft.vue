<script setup lang="ts">
import DraftPlan from './DraftPlan.vue'
import { reminders } from './training'
import { computed, nextTick, ref, watch } from 'vue'
import { catalog, hero, icon, lanes, matches, type Hero } from './data'
import { pool, member, ranks, focuses } from './pool'

type Reason = { ally: string; why: string; reply: string }
type Candidate = {
  id: string; rank: number; matchup: boolean
  fit: { bonus: number; reasons: string[] }
  counter: Hero['picks'][number] | null
  threat: Hero['bans'][number] | null
}
type Result = { bans: { id: string; reasons: Reason[] }[]; picks: Candidate[] }
const props = defineProps<{ query: string }>()
const emit = defineEmits<{ clear: []; edit: []; detail: [id: string]; battle: [a: string,b: string] }>()
const lane = ref(pool.lane)
const intended = ref('')
const locked = ref('')
async function confirmPick(id:string) {
  locked.value=id
  emit('clear')
  await nextTick()
  document.querySelector('.strategy')?.scrollIntoView({block:'start'})
}
const enemy = ref('')
const unavailable = ref<string[]>([])
const allies = ref<string[]>([])
const opponents = ref<string[]>([])
const taken = computed(() => new Set([...allies.value, ...opponents.value, ...unavailable.value, enemy.value]))
const result = ref<Result>()
const failed = ref(false)
const retry = ref(0)
const roster = computed(() => pool.members.filter(m => hero(m.id) && !taken.value.has(m.id) && (!lane.value || hero(m.id).roles.includes(String(lane.value)))))
const options = computed(() => props.query.trim() ? catalog.value.heroes.filter(h =>
  h.id!==locked.value && !taken.value.has(h.id) && matches(h, props.query)) : [])
const body = computed(() => JSON.stringify({
  lane: lane.value, members: pool.members.map(({ id,rank }) => ({ id,rank })),
  enemy: enemy.value || null, intended: enemy.value ? null : intended.value || null,
  unavailable: unavailable.value, allies: allies.value, opponents: opponents.value,
}))
function choose(id: string) {
  if (opponents.value.includes(id)) {
    opponents.value = opponents.value.filter(x => x !== id)
    if (enemy.value) opponents.value.push(enemy.value)
  }
  if (!id) locked.value=''
  enemy.value = id
  emit('clear')
}
function block(id: string) {
  if (intended.value === id) intended.value = ''
  if (!unavailable.value.includes(id)) unavailable.value.push(id)
  emit('clear')
}
function reset() {
  locked.value=''
  choose('')
  intended.value = ''
  lane.value = pool.lane
  unavailable.value = []
  allies.value = []
  opponents.value = []
}
function matchup(id: string) {
  return catalog.value.matches.find(m => m.ally === id && m.enemy === enemy.value)
}
watch(taken, ids => {
  if (ids.has(locked.value)) locked.value=''
})
watch(lane,()=>{locked.value=''})
watch(roster, list => {
  if (!list.some(m => m.id === intended.value)) intended.value = ''
})
watch([body, retry, locked], async ([payload], _, cleanup) => {
  result.value = undefined
  failed.value = false
  if (locked.value || !roster.value.length) return
  const controller = new AbortController()
  let current = true
  const timer = setTimeout(() => controller.abort(), 6500)
  cleanup(() => { current = false; controller.abort(); clearTimeout(timer) })
  try {
    const response = await fetch('/api/v1/draft', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: payload, signal: controller.signal,
    })
    if (!response.ok) throw Error()
    const data: Result = await response.json()
    if (current) result.value = data
  } catch {
    if (current) failed.value = true
  } finally {
    clearTimeout(timer)
  }
}, { immediate: true })
</script>

<template>
  <section class="draft">
    <div class="tools">
      <label>本局位置
        <select v-model="lane">
          <option v-for="(name,i) in lanes" :key="i" :value="i">{{ name }}</option>
        </select>
      </label>
      <label v-if="!enemy">准备玩
        <select v-model="intended">
          <option value="">综合英雄池</option>
          <option v-for="m in roster" :key="m.id" :value="m.id">{{ hero(m.id).name }}</option>
        </select>
      </label>
      <button v-else class="accent" @click="choose('')">对手 · {{ hero(enemy).name }} ×</button>
      <button @click="emit('edit')">管理英雄池 ↗</button>
      <button @click="reset">重置本局</button>
    </div>
    <div class="lookup" v-if="query.trim()">
      <p v-if="!options.length">未找到可选英雄，请检查名字或已选禁列表。</p>
      <div class="option" v-for="h in options" :key="h.id">
        <b>{{ h.name }} <small>{{ h.title }}</small></b>
        <button v-if="enemy" class="btn primary" @click="confirmPick(h.id)">我已选这位</button>
        <button class="accent" @click="choose(h.id)">设为对手</button>
        <button :disabled="allies.length >= 4" @click="allies.push(h.id); emit('clear')">加入我方</button>
        <button :disabled="opponents.length >= 4" @click="opponents.push(h.id); emit('clear')">敌方其他</button>
        <button @click="block(h.id)">已选禁</button>
      </div>
    </div>
    <div class="excluded">我方队友 {{ allies.length }}/4
      <button v-for="id in allies" :key="id" @click="allies = allies.filter(x => x !== id)">{{ hero(id).name }} ×</button>
    </div>
    <div class="excluded">敌方其他 {{ opponents.length }}/4
      <span v-for="id in opponents" :key="id">
        <button @click="opponents = opponents.filter(x => x !== id)">{{ hero(id).name }} ×</button>
        <button class="accent" @click="choose(id)">转为对手</button>
      </span>
    </div>
    <div v-if="unavailable.length" class="excluded">已选禁
      <button v-for="id in unavailable" :key="id" @click="unavailable = unavailable.filter(x => x !== id)">{{ hero(id).name }} ×</button>
    </div>
    <p class="hint" v-if="locked && enemy">用顶部搜索补齐阵容，作战卡会自动更新。确认选人仅在本页生效。</p>
    <p class="hint" v-else-if="enemy">点击「确认选用」生成作战卡。已经选好其他英雄？在顶部搜索后点「我已选这位」。</p>
    <p class="hint" v-else>用顶部搜索添加双方英雄。先「设为对手」，再确认自己使用的英雄。</p>
    <DraftPlan v-if="locked && enemy" :key="JSON.stringify([locked,enemy])"
      :ally="locked" :enemy="enemy" :lane="lane" :allies="allies" :opponents="opponents" @unlock="locked=''" />
    <div v-else-if="!pool.members.length" class="empty">先把排位常玩的英雄加入英雄池。 <button class="accent" @click="emit('edit')">去添加 →</button></div>
    <p v-else-if="!roster.length" class="empty">这个位置没有可用的池内英雄，请调整位置或已选禁名单。</p>
    <p v-else-if="failed" role="alert">推荐服务暂不可用，请通过本地 Spring Boot 服务打开。 <button class="accent" @click="retry++">重试</button></p>
    <p v-else-if="!result" role="status">正在整理对局建议…</p>
    <template v-else>
      <template v-if="result.picks.length">
        <h2>{{ enemy ? '对线' + hero(enemy).name : '阵容推荐' }}</h2>
        <p class="hint">综合熟练度与对线记录。按已选英雄的典型能力估算，每补一项加 1 分，最多加 2 分。同分优先熟练英雄，排名不代表胜率。</p>
        <article v-for="c in result.picks" :key="c.id">
          <button class="champ" @click="emit('detail',c.id)">
            <img :src="icon(c.id)" alt="" />
            <span>{{ hero(c.id).name }}<small>{{ ranks[c.rank] }}</small></span>
          </button>
          <div>
            <p v-if="c.fit?.bonus" class="accent">阵容 +{{ c.fit.bonus }} · {{ c.fit.reasons.join('；') }}</p>
            <template v-if="c.counter"><b>反选依据</b>　{{ c.counter.plan }}<p>注意 · {{ c.counter.risk }}</p></template>
            <template v-if="c.threat"><b class="accent">对线风险</b>　{{ c.threat.why }}<p>应对 · {{ c.threat.reply }}</p></template>
            <p v-if="enemy && !c.counter && !c.threat">暂无克制记录，确认选用后可查看阵容和打法建议。</p>
            <p v-if="enemy && matchup(c.id)"><b>{{ focuses[pool.focus] }}</b>　{{ matchup(c.id)?.steps[pool.focus] }}</p>
            <p class="personal" v-for="g in (enemy ? reminders(c.id,enemy) : [])" :key="g.id">训练 · {{ g.topic }}　{{ g.text }}</p>
            <p class="personal" v-if="member(c.id)?.note">{{ member(c.id)?.note }}</p>
          </div>
          <div class="actions">
            <button v-if="enemy" class="btn primary" @click="confirmPick(c.id)">确认选用</button>
            <button class="btn" v-if="c.matchup && matchup(c.id)" @click="emit('battle',c.id,enemy)">对线攻略</button>
            <button @click="block(c.id)">已选禁</button>
          </div>
        </article>
      </template>
      <template v-if="!enemy">
        <h2>建议 Ban 谁</h2>
        <p class="hint">按熟练度和禁用优先级加权，同一威胁影响多名英雄时累加。只显示前三名。</p>
        <p v-if="!result.bans.length">已收录的禁用目标均不可选。</p>
        <article v-for="target in result.bans" :key="target.id">
          <button class="champ" @click="emit('detail',target.id)">
            <img :src="icon(target.id)" alt="" />{{ hero(target.id).name }}
          </button>
          <div>
            <small v-if="member(target.id)" class="accent">也是你的{{ ranks[member(target.id)!.rank] }}英雄</small>
            <div v-for="r in target.reasons" :key="r.ally" class="reason">
              <b>{{ hero(r.ally).name }}</b>　{{ r.why }}
              <details><summary>没禁到怎么打</summary>{{ r.reply }}</details>
            </div>
          </div>
          <div class="actions">
            <button class="btn" @click="block(target.id)">已禁用</button>
            <button @click="choose(target.id)">对面选了 →</button>
          </div>
        </article>
      </template>
    </template>
  </section>
</template>

<style scoped>
.tools,.excluded,.option,.champ,.actions{display:flex;align-items:center;gap:16px;flex-wrap:wrap}
.excluded span{display:flex;gap:8px}
.option button:disabled{opacity:.45;cursor:default}
.tools{padding:14px 0;border-block:1px solid var(--line)}
.tools button:last-child{margin-left:auto}
select{margin-left:6px}
.accent,summary{color:var(--red)}
.excluded,.hint,small,summary{font-size:14px}
.excluded,.hint{margin:14px 0}
.hint,small{color:var(--quiet)}
.lookup{max-height:230px;overflow:auto}
.option{padding:10px 0;border-bottom:1px solid var(--line)}
.option b{margin-right:auto}
h2{margin-top:32px}
article{display:grid;grid-template-columns:190px 1fr 120px;gap:24px;align-items:start;padding:22px 0;border-top:1px solid var(--line)}
.champ{font-size:18px;font-weight:650;flex-wrap:nowrap;text-align:left}
.champ img{width:52px;height:52px;border-radius:3px}
.champ small{display:block;font-weight:400}
.actions{flex-direction:column;font-size:14px}
article p,details,.reason+.reason{margin-top:8px}
summary{cursor:pointer}
@media(max-width:760px){article{grid-template-columns:1fr;gap:12px}.actions{flex-direction:row}.tools{gap:10px;font-size:14px}.champ img{width:40px;height:40px}}
</style>
