<script setup lang="ts">
import { member, ranks } from './pool'
import { ref, watch } from 'vue'
import { hero, lanes, catalog, icon, type Hero } from './data'
const props = defineProps<{ h: Hero; pick: boolean; favorites: Set<string> }>()
defineEmits<{ detail: [id: string]; battle: [a: string, b: string] }>()
const mode = ref(props.pick)
watch(
  () => [props.h.id, props.pick],
  () => (mode.value = props.pick),
)
function has(a: string, b: string) {
  return catalog.value.matches.some((m) => m.ally === a && m.enemy === b)
}
</script>
<template>
  <section class="ban-panel">
    <div class="ban-head">
      <div class="perspective">
        <button :aria-pressed="!mode" @click="mode = false">建议 Ban</button>
        <button :aria-pressed="mode" @click="mode = true">对面选了，拿谁打？</button>
      </div>
      <span>{{ lanes[+h.roles[0]] }} · {{ h.name }}　/　对位经验</span>
    </div>
    <template v-if="mode">
      <div v-for="p in h.picks" :key="p.ours" class="ban-line">
        <img :src="icon(p.ours)" alt="" />
        <div>
          <div class="ban-name">
            <strong>{{ hero(p.ours).name }}</strong
            ><small>{{ hero(p.ours).title }}</small
            ><span v-if="member(p.ours)">英雄池 · {{ ranks[member(p.ours)!.rank] }}</span>
            <span v-if="favorites.has(p.ours)">★ 已收藏</span>
            <button v-if="has(p.ours, h.id)" @click="$emit('battle', p.ours, h.id)">对线攻略 →</button>
          </div>
          <p>{{ p.plan }}</p>
          <div class="risk">注意：{{ p.risk }}</div>
          <button class="pick-link" @click="$emit('detail', p.ours)">
            查看{{ hero(p.ours).name }} →
          </button>
        </div>
      </div>
    </template>
    <template v-else>
      <div v-for="(b, i) in h.bans" :key="b.target" class="ban-line">
        <img :src="icon(b.target)" alt="" />
        <div>
          <div class="ban-name">
            <span>{{ i ? '备选' : '优先禁用' }}</span
            ><strong>{{ hero(b.target).name }}</strong
            ><small>{{ hero(b.target).title }}</small>
            <button v-if="has(h.id, b.target)" @click="$emit('battle', h.id, b.target)">
              对线攻略 →
            </button>
          </div>
          <p>{{ b.why }}</p>
          <details>
            <summary>没禁到怎么打？</summary>
            <p>{{ b.reply }}</p>
          </details>
        </div>
      </div>
    </template>
  </section>
</template>
