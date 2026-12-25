<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { addHero, member, removeHero } from './pool'
import Advice from './Advice.vue'
import { art, hero, cdn, version, lanes, text, catalog, request, type Hero } from './data'
const props = defineProps<{ h: Hero; favorites: Set<string>; initialTab?: number }>()
const emit = defineEmits<{ detail: [id: string]; battle: [a: string, b: string] }>()
type Spell = { name: string; description: string; cooldownBurn?: string }
type Info = {
  allytips: string[]
  enemytips: string[]
  passive: Spell
  spells: Spell[]
  skins: { name: string; num: number; parentSkin?: number }[]
}
type Item = {
  name: string
  description: string
  maps: Record<string, boolean>
  gold: { total: number; purchasable: boolean }
  inStore?: boolean
  requiredChampion?: string
}
type Path = { name: string; slots: { runes: { name: string; icon: string; shortDesc: string }[] }[] }
const tab = ref(props.initialTab ?? 0),
  info = ref<Info>(),
  items = ref<Record<string, Item>>({}),
  paths = ref<Path[]>([])
const path = ref(0),
  skin = ref(0),
  search = ref(''),
  error = ref(false),
  loading = ref(false)
const skins = computed(() => info.value?.skins.filter((s) => !s.parentSkin) ?? [])
const equipment = computed(() =>
  Object.entries(items.value)
    .filter(
      ([, t]) =>
        t.maps?.['11'] &&
        t.gold.purchasable &&
        t.inStore !== false &&
        !t.requiredChampion &&
        t.gold.total > 0 &&
        t.name.includes(search.value.trim()),
    )
    .sort((a, b) => b[1].gold.total - a[1].gold.total),
)
const labels: Record<string, string> = catalog.value.labels
const slugs: Record<string, string> = {
  MonkeyKing: 'wukong',
  Renata: 'renata-glasc',
  JarvanIV: 'jarvan-iv',
  AurelionSol: 'aurelion-sol',
  DrMundo: 'dr-mundo',
  TahmKench: 'tahm-kench',
  MasterYi: 'master-yi',
  LeeSin: 'lee-sin',
  XinZhao: 'xin-zhao',
  MissFortune: 'miss-fortune',
  TwistedFate: 'twisted-fate',
}
const pairs = computed(() => catalog.value.matches.filter((m) => m.ally === props.h.id))
let epoch = 0
async function load() {
  const base = cdn + version.value + '/data/zh_CN/',
    n = ++epoch,
    id = props.h.id
  loading.value = true
  error.value = false
  try {
    if ((tab.value === 0 || tab.value === 4) && !info.value) {
      const r = await request<{ data: Record<string, Info> }>(base + 'champion/' + id + '.json')
      if (n === epoch) info.value = r.data[id]
    } else if ((tab.value === 1 || tab.value === 2) && !Object.keys(items.value).length) {
      const r = await request<{ data: Record<string, Item> }>(base + 'item.json')
      if (n === epoch) items.value = r.data
    } else if (tab.value === 3 && !paths.value.length) {
      const r = await request<Path[]>(base + 'runesReforged.json')
      if (n === epoch) paths.value = r
    }
  } catch {
    if (n === epoch) error.value = true
  } finally {
    if (n === epoch) loading.value = false
  }
}
watch(version, () => {
  info.value = undefined
  items.value = {}
  paths.value = []
  skin.value = 0
  load()
})
watch(tab, load, { immediate: true })
</script>
<template>
  <div class="cover">
    <img class="wall" :src="art(h.id)" alt="" />
    <div class="eyebrow">{{ h.id.toUpperCase() }}</div>
    <h2>{{ h.name }}</h2>
    {{ h.title }}　/　{{ [...h.roles].map((n) => lanes[+n]).join(' · ') }}
  </div>
  <div class="body">
    <button class="pool-action" :aria-pressed="!!member(h.id)" @click="member(h.id) ? removeHero(h.id) : addHero(h.id)">
      {{ member(h.id) ? '已在英雄池 · 移除' : '＋ 加入英雄池' }}
    </button>
    <p class="personal" v-if="member(h.id)?.note">我的提醒 · {{ member(h.id)?.note }}</p>
    <div class="chapters">
      <template v-for="(name, i) in ['打法与技能', '出装加点', '装备库', '符文库', '皮肤']" :key="name">
        <button v-if="i !== 1 || h.build" :aria-pressed="tab === i" @click="tab = i">{{ name }}</button>
      </template>
    </div>
    <template v-if="tab === 0">
      <Advice
        :h="h"
        :favorites="favorites"
        :pick="false"
        @detail="emit('detail', $event)"
        @battle="(a, b) => emit('battle', a, b)"
      />
      <div class="row">
        <button class="btn" v-for="m in pairs" :key="m.enemy" @click="emit('battle', h.id, m.enemy)">
          对线 {{ hero(m.enemy).name }} →
        </button>
      </div>
      <template v-if="h.guide.length"
        ><h3>{{ h.guide[0] }}</h3>
        <p>{{ h.guide[1] }}</p>
        <h3>连招练习</h3>
        <p class="combo">{{ h.guide[2] }}</p>
        <p>{{ h.guide[3] }}</p>
        <h3>团战思路</h3>
        <p>{{ h.guide[4] }}</p>
        <h3>常见失误</h3>
        <p>{{ h.guide[5] }}</p></template
      >
      <div v-else class="note">基础图鉴 · 暂未收录详细打法</div>
      <template v-if="info">
        <h3 v-if="info.allytips.length">使用技巧</h3>
        <p v-for="t in info.allytips" :key="t">{{ text(t) }}</p>
        <h3 v-if="info.enemytips.length">对抗技巧</h3>
        <p v-for="t in info.enemytips" :key="t">{{ text(t) }}</p>
        <h3>技能说明 · {{ version }}</h3>
        <div class="skill" v-for="(s, i) in [info.passive, ...info.spells]" :key="i">
          <b>{{ ['被动', 'Q', 'W', 'E', 'R'][i] }}</b>
          <div>
            <strong>{{ s.name }}</strong>
            <p>{{ text(s.description) }}</p>
            <div class="note" v-if="s.cooldownBurn">基础冷却 {{ s.cooldownBurn }} 秒</div>
          </div>
        </div>
      </template>
    </template>
    <div id="extra">
      <template v-if="tab === 1 && h.build">
        <h3>技能加点</h3>
        <div class="levels">
          <div v-for="(k, i) in h.build.levels" :key="i">
            <small>{{ i + 1 }}</small
            ><strong :class="'key' + k">{{ k }}</strong>
          </div>
        </div>
        <p v-if="h.id === 'Aphelios'">Q、W、E 分别提升攻击力、攻击速度和穿甲，大招自动升级。</p>
        <p v-else-if="h.id === 'Jayce'">两种形态共用加点，变形技能自动升级。</p>
        <p v-else-if="h.id === 'Udyr'">四个技能都是基础姿态，这套路线主升 Q，兼顾追击。</p>
        <p v-else-if="h.id === 'Yuumi'">开局自带一级 W，表中只列手动分配的技能点。</p>
        <h3>出装思路</h3>
        <p>{{ h.build.gearNote }}</p>
        <div class="kit">
          <div v-for="(k, i) in h.build.items" :key="k">
            <small>{{ ['出门', '先买', '后续', '可选'][i] }}</small>
            <details>
              <summary>
                <img :src="cdn + version + '/img/item/' + k + '.png'" alt="" />{{
                  items[k]?.name || labels[k]
                }}<small v-if="items[k]">{{ items[k].gold.total }} 金币</small>
              </summary>
              <p>{{ text(items[k]?.description) || '暂未获取到装备信息' }}</p>
            </details>
          </div>
        </div>
        <h3>{{ h.build.rune }} · 副系{{ h.build.secondary }}</h3>
        <p>{{ h.build.runeNote }}</p>
      </template>
      <template v-if="tab === 2">
        <label class="search"
          ><input type="search" v-model="search" placeholder="搜索峡谷装备" aria-label="搜索装备"
        /></label>
        <div class="library">
          <details v-for="[k, t] in equipment" :key="k">
            <summary>
              <img loading="lazy" :src="cdn + version + '/img/item/' + k + '.png'" alt="" />{{ t.name
              }}<small>{{ t.gold.total }} 金币</small>
            </summary>
            <p>{{ text(t.description) }}</p>
          </details>
        </div>
        <p v-if="!loading && !error && !equipment.length">没有找到这件装备</p>
      </template>
      <template v-if="tab === 3 && paths.length">
        <select v-model="path" aria-label="符文系">
          <option v-for="(p, i) in paths" :key="p.name" :value="i">{{ p.name }}</option>
        </select>
        <div v-for="(slot, i) in paths[path].slots" :key="i">
          <h3>{{ i ? '第 ' + i + ' 行' : '基石符文' }}</h3>
          <details v-for="r in slot.runes" :key="r.name">
            <summary><img :src="cdn + 'img/' + r.icon" alt="" />{{ r.name }}</summary>
            <p>{{ text(r.shortDesc) }}</p>
          </details>
        </div>
      </template>
      <template v-if="tab === 4 && skins.length">
        <div class="splash">
          <img :key="skin" :src="art(h.id, skins[skin].num)" alt="原画暂不可用" />
        </div>
        <div class="gallery">
          <button @click="skin = (skin + skins.length - 1) % skins.length" aria-label="上一张">←</button
          >{{ skin + 1 }} / {{ skins.length
          }}<button @click="skin = (skin + 1) % skins.length" aria-label="下一张">→</button>
        </div>
        <select v-model="skin" aria-label="选择皮肤">
          <option v-for="(s, i) in skins" :key="s.num" :value="i">
            {{ s.num ? s.name : '经典原画' }}
          </option>
        </select>
      </template>
      <div class="note" v-if="loading">正在读取 Riot 资料…</div>
      <div class="note" v-if="error">
        Riot 数据暂不可用。<button class="btn" @click="load">重试</button>
      </div>
    </div>
    <div class="row">
      <a
        target="_blank"
        rel="noopener"
        :href="
          'https://www.leagueoflegends.com/en-us/champions/' + (slugs[h.id] || h.id.toLowerCase()) + '/'
        "
        >官方英雄页 ↗</a
      >
    </div>
  </div>
</template>
