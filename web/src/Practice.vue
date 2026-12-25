<script setup lang="ts">
import { computed } from 'vue'
import type { Goal } from './training'
import { progress, recordAttempt } from './practice'

const props = defineProps<{ goal: Goal }>()
const recent = computed(() => progress(props.goal.attempts))
function record(success: boolean) {
  props.goal.attempts = recordAttempt(props.goal.attempts, success)
}
</script>

<template>
  <div class="practice">
    <div v-if="!goal.done" class="actions">
      赛后自评
      <button @click="record(true)">做到了</button>
      <button @click="record(false)">没做到</button>
    </div>
    <span role="status">
      <template v-if="recent.count">近 {{ recent.count }} 次做到 {{ recent.hits }} 次 · 上次{{ goal.attempts[0].success ? '做到了' : '没做到' }}</template>
      <template v-else>暂无自评</template>
    </span>
    <details v-if="recent.count">
      <summary>自评明细（{{ goal.attempts.length }}）</summary>
      <button @click="goal.attempts.shift()">撤销最近一次</button>
      <ol>
        <li v-for="(attempt,i) in goal.attempts" :key="i">
          {{ new Date(attempt.at).toLocaleString('zh-CN') }} · {{ attempt.success ? '做到了' : '没做到' }}
        </li>
      </ol>
    </details>
  </div>
</template>

<style scoped>
.practice{font-size:13px;color:var(--quiet);margin:6px 0;white-space:normal}
.actions{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin-bottom:4px}
button{color:var(--red);border:1px solid var(--line);padding:4px 10px;border-radius:4px}
button:hover{background:#bf392a09}
summary,button{cursor:pointer}
details{margin-top:4px}
ol{max-height:150px;overflow:auto;padding-left:24px}
</style>
