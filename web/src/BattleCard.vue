<script setup lang="ts">
import Practice from './Practice.vue'
import { reminders, unsaved } from './training'
import { computed, ref, watch } from 'vue'
import { catalog, hero, icon, request, type Match, type Hero } from './data'
import { focuses, member, pool } from './pool'
type Card = {
  matchup: Match | null
  counter: Hero['picks'][number] | null
  threat: Hero['bans'][number] | null
  opening: string; combo: string; teamfight: string; mistake: string
  levels: string[]; rune: string; gank: string | null
}
const props = defineProps<{ ally: string; enemy: string; fromDuel: boolean }>()
defineEmits<{ back: [] }>()
const jungler = ref('')
const card = ref<Card>()
const failed = ref(false)
const retry = ref(0)
const choices = computed(() => catalog.value.heroes.filter(h =>
  h.roles.includes('2') && ![props.ally,props.enemy].includes(h.id))
  .sort((a,b) => a.name.localeCompare(b.name,'zh-CN')))
watch([jungler,retry], async ([id],_,cleanup) => {
  let current = true
  cleanup(() => { current = false })
  failed.value = false
  card.value = undefined
  try {
    const params = new URLSearchParams({ ally: props.ally, enemy: props.enemy, jungler: id })
    const data = await request<Card>('/api/v1/battle-card?' + params)
    if (current) card.value = data
  } catch {
    if (current) failed.value = true
  }
}, { immediate: true })
</script>

<template>
  <section class="brief">
    <div class="eyebrow">本局作战卡　<button v-if="fromDuel" @click="$emit('back')">← 返回对线攻略</button></div>
    <h2>
      <img :src="icon(ally)" alt="" />{{ hero(ally).name }}
      <i>VS</i>
      <img :src="icon(enemy)" alt="" />{{ hero(enemy).name }}
    </h2>
    <label>敌方打野
      <select v-model="jungler">
        <option value="">暂未确定</option>
        <option v-for="h in choices" :key="h.id" :value="h.id">{{ h.name }} · {{ h.title }}</option>
      </select>
    </label>
    <div class="personal" v-for="g in reminders(ally,enemy)" :key="g.id">
      训练 · {{ g.topic }}　{{ g.text }}
      <Practice :goal="g" />
    </div>
    <p v-if="unsaved" role="alert">训练记录未能读写，刷新后可能丢失。</p>
    <p class="personal" v-if="member(ally)?.note">我的提醒 · {{ member(ally)?.note }}</p>
    <p v-if="failed" role="alert">作战卡需要本地服务，请确认已启动。 <button @click="retry++">重试</button></p>
    <p v-else-if="!card" role="status">正在整理本局要点…</p>
    <template v-else>
      <p class="setup" v-if="card.levels.length">前三点　{{ card.levels.join(' → ') }}　 ·　{{ card.rune }}</p>
      <div class="line warn" v-if="card.gank"><b>防抓</b><span>{{ card.gank }}</span></div>
      <template v-if="card.matchup">
        <h3>{{ card.matchup.title }}</h3>
        <div v-for="(text,i) in card.matchup.steps" :key="i" class="line" :class="{warn:i===3,focus:pool.focus===i}">
          <b>{{ focuses[i] }}</b><span>{{ text }}</span>
        </div>
      </template>
      <template v-else>
        <h3>暂无这组分阶段对线攻略</h3>
        <div v-if="card.threat" class="line warn"><b>对位风险</b><span>{{ card.threat.why }}{{ card.threat.reply }}</span></div>
        <div v-if="card.counter" class="line"><b>反选思路</b><span>{{ card.counter.plan }}{{ card.counter.risk }}</span></div>
        <div v-if="card.opening" class="line"><b>通用打法</b><span>{{ card.opening }}</span></div>
        <div v-if="card.mistake" class="line"><b>常见失误</b><span>{{ card.mistake }}</span></div>
      </template>
      <div class="line" v-if="card.combo"><b>常用连招</b><span>{{ card.combo }}</span></div>
      <div class="line" v-if="card.teamfight"><b>团战</b><span>{{ card.teamfight }}</span></div>
    </template>
  </section>
</template>

<style scoped>
.brief{padding:26px 32px;font-size:14px;line-height:1.55}
h2,label{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:12px 0}
h2{font-size:22px}
img{width:36px;height:36px;border-radius:3px}
i,.setup{color:var(--quiet);font-size:13px}
select{max-width:100%}
.line{display:grid;grid-template-columns:68px 1fr;padding:10px 0;border-top:1px solid var(--line)}
.focus{background:#bf392a09}
.warn b,button{color:var(--red)}
h3{font-size:17px;margin:15px 0 8px}
p{margin:10px 0}
@media(max-width:530px){.brief{padding:18px}h2{font-size:17px;gap:6px}img{width:26px;height:26px}}
</style>
