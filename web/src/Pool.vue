<script setup lang="ts">
import {username} from './account.ts'
import { computed, ref } from 'vue'
import { catalog, hero, icon, lanes, matches } from './data'
import { pool, poolError, focuses, ranks, addHero, removeHero, member } from './pool'

const props = defineProps<{ query: string; favorites: Set<string> }>()
const emit = defineEmits<{ detail: [id: string]; battle: [a: string, b: string]; clear: [] }>()
const example = ['Gnar', 'Rumble', 'Camille']
const opponent = ref('')
const searching = computed(() => !!props.query.trim())
const candidates = computed(() => catalog.value.heroes.filter(h =>
  !member(h.id) && (searching.value ? matches(h, props.query) : props.favorites.has(h.id))))
const onLane = (id: string) => !pool.lane || hero(id).roles.includes(String(pool.lane))
const roster = computed(() => pool.members.filter(m => hero(m.id)).sort((a,b) =>
  Number(onLane(b.id)) - Number(onLane(a.id)) || a.rank - b.rank))
const duels = computed(() => catalog.value.matches.filter(m => member(m.ally)))
const enemies = computed(() => [...new Set(duels.value.map(m => m.enemy))].map(hero)
  .sort((a,b) => a.name.localeCompare(b.name,'zh-CN')))
const filtered = computed(() => roster.value.filter(m => !opponent.value ||
  duels.value.some(d => d.ally === m.id && d.enemy === opponent.value)))
function rows(id: string) {
  return duels.value.filter(m => m.ally === id && (!opponent.value || m.enemy === opponent.value))
}
function starter() {
  example.forEach(addHero)
  if (!pool.lane) pool.lane = 1
}
</script>

<template>
  <section class="pool">
    <div v-if="searching || candidates.length" class="suggest">
      <strong>{{ searching ? '添加英雄' : '从收藏添加' }}</strong>
      <button v-for="h in candidates" :key="h.id" @click="addHero(h.id); emit('clear')">＋ {{ h.name }}</button>
      <span v-if="!candidates.length">没有可添加的结果，请检查名字或查看下方英雄池。</span>
      <button v-if="searching" @click="emit('clear')">清空搜索</button>
    </div>
    <div class="settings">
      <label>常用位置
        <select v-model="pool.lane">
          <option v-for="(l,i) in lanes" :key="i" :value="i">{{ i ? l : '不限' }}</option>
        </select>
      </label>
      <label>对线先看
        <select v-model="pool.focus">
          <option v-for="(f,i) in focuses" :key="i" :value="i">{{ f }}</option>
        </select>
      </label>
      <label>已收录对手
        <select v-model="opponent" :disabled="!enemies.length && !opponent">
          <option value="">全部对手</option>
          <option v-for="e in enemies" :key="e.id" :value="e.id">{{ e.name }}</option>
        </select>
      </label>
    </div>
    <p class="hint" role="status">{{ username ? '英雄池保存在当前训练账号中。' : poolError ? '浏览器保存失败，本次修改可能在刷新后丢失。' : '仅保存在当前浏览器和访问地址。常用位置排在前面，同位置按主力、备选、练习中排序。' }}</p>
    <div v-if="!roster.length" class="intro">
      <h2>这局你准备拿谁？</h2>
      <p>搜索英雄加入排位英雄池，或从这三位上单开始。</p>
      <button class="btn primary" @click="starter">加入纳尔、兰博、青钢影</button>
    </div>
    <p v-else-if="!filtered.length">当前英雄池没有这组攻略。<button @click="opponent = ''">显示全部</button></p>
    <article v-for="m in filtered" :key="m.id">
      <div class="identity">
        <button class="face" @click="emit('detail', m.id)">
          <img :src="icon(m.id)" alt="" />
          <span><strong>{{ hero(m.id).name }}</strong><small>{{ hero(m.id).title }}</small></span>
        </button>
        <select v-model="m.rank" :aria-label="hero(m.id).name + '熟练度'">
          <option v-for="(r,i) in ranks" :key="i" :value="i">{{ r }}</option>
        </select>
        <button class="remove" :aria-label="'移除' + hero(m.id).name" @click="removeHero(m.id); opponent = ''">移除</button>
      </div>
      <div class="practice">
        <div v-if="!opponent" class="pairlinks">
          <b>对线</b>
          <button v-for="d in rows(m.id)" :key="d.enemy" @click="emit('battle',m.id,d.enemy)">{{ hero(d.enemy).name }} ↗</button>
          <span v-if="!rows(m.id).length">暂无专属对局</span>
          <button @click="emit('detail',m.id)">打法与禁用建议 →</button>
        </div>
        <template v-else>
          <button v-for="d in rows(m.id)" :key="d.enemy" class="preview" @click="emit('battle',m.id,d.enemy)">
            <strong>{{ focuses[pool.focus] }} · {{ d.title }} ↗</strong>
            <p>{{ d.steps[pool.focus] }}</p>
          </button>
        </template>
        <textarea v-model="m.note" rows="2" maxlength="120" :aria-label="hero(m.id).name + '个人笔记'" placeholder="留给下次排位的提醒，最多 120 字"></textarea>
      </div>
    </article>
  </section>
</template>

<style scoped>
.settings,.identity,.face,.pairlinks,.suggest{display:flex;align-items:center;flex-wrap:wrap;gap:12px}
.settings{gap:14px 32px;padding:14px 0;border-block:1px solid var(--line)}
select{background:var(--paper);border:1px solid var(--line);border-radius:3px;padding:6px 9px}
label select{margin-left:8px}
.hint,.remove,small,.intro p{color:var(--quiet);font-size:13px}
.hint{margin:12px 0 20px}
.intro{padding:48px 0;text-align:center}
.intro p{margin:8px 0 20px;font-size:15px}
.suggest{margin:10px 0 20px;max-height:190px;overflow:auto}
.suggest button,.pairlinks button,.remove:hover,.preview strong{color:var(--red)}
.suggest button:hover,.pairlinks button:hover{text-decoration:underline}
article{display:grid;grid-template-columns:minmax(315px,30%) 1fr;gap:24px;align-items:start;padding:24px 0;border-bottom:1px solid var(--line)}
.face,.preview{text-align:left}
.face img{width:54px;height:54px;border-radius:3px;background:#e5e2d9}
.face strong{font-size:18px}
small{display:block}
textarea{display:block;font:inherit;font-size:14px;color:var(--ink);width:100%;resize:vertical;margin-top:12px;border:1px solid var(--line);border-radius:3px;background:#fff9;padding:9px 12px}
.preview p{margin-top:6px;color:var(--ink)}
@media(max-width:850px){article{grid-template-columns:1fr;gap:14px}.settings{gap:10px;font-size:14px}}
</style>
