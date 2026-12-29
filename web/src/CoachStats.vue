<script setup lang="ts">
import {onUnmounted,ref,watch} from 'vue'
import Trace,{type TraceData} from './Trace.vue'
type Usage={calls:number;failures:number;unreported:number;input:number;output:number;
  cacheHit:number;cacheMiss:number;unclassified:number}
type Stats={cloud?:Usage;requests:number;failures:number;interrupted:number;answered:number;partial:number;insufficient:number;p95Ms:number;
  lookups:number;hits:number;modelAnswers:number;fallbacks:number;recent:TraceData[]}
const props=defineProps<{busy:boolean}>()
const opened=ref(false)
const stats=ref<Stats>()
const failed=ref(false)
let pending:AbortController|undefined
const ratio=(n:number,d:number)=>d?Math.round(n*1000/d)/10+'%':'—'
async function refresh() {
  pending?.abort()
  const controller=new AbortController()
  pending=controller
  failed.value=false
  try {
    const response=await fetch('/api/v1/coach/metrics',{signal:controller.signal})
    if (!response.ok) throw Error()
    const data=await response.json()
    if (pending===controller) stats.value=data
  } catch { if (!controller.signal.aborted) failed.value=true }
}
function toggle(event:Event) {
  opened.value=(event.target as HTMLDetailsElement).open
  if (opened.value) void refresh()
  else pending?.abort()
}
watch(()=>props.busy,busy=>{if (!busy && opened.value) void refresh()})
onUnmounted(()=>pending?.abort())
</script>
<template>
  <details class="stats" @toggle="toggle">
    <summary>教练运行统计</summary>
    <button @click="refresh">刷新</button>
    <small>本机最近 100 次对话请求 · 服务重启后清空</small>
    <section v-if="stats?.cloud?.calls" class="usage">
      <b>DeepSeek · 本次服务启动以来的所有功能</b>
      <p>已发起 {{ stats.cloud.calls }} 次，失败 {{ stats.cloud.failures }} 次。已知输入 {{ stats.cloud.input }} Token，输出 {{ stats.cloud.output }} Token。</p>
      <small>输入缓存命中 {{ stats.cloud.cacheHit }}，未命中 {{ stats.cloud.cacheMiss }}，未分类 {{ stats.cloud.unclassified }}。另有 {{ stats.cloud.unreported }} 次未取得完整用量，费用以服务商账单为准。</small>
    </section>
    <p v-if="failed" role="alert">暂时无法读取，请确认本地服务已更新。</p>
    <p v-else-if="!stats">正在读取…</p>
    <p v-else-if="!stats.requests">还没有记录，试着问一次对线问题。</p>
    <template v-else>
      <div class="grid">
        <div>对话请求<b>{{ stats.requests }}</b>已回答 {{ stats.answered }} 次</div>
        <div>总耗时 P95<b>{{ stats.requests>stats.failures+stats.interrupted ? stats.p95Ms+' ms' : '—' }}</b>不含失败或中断</div>
        <div>检索有结果<b>{{ ratio(stats.hits,stats.lookups) }}</b>{{ stats.hits }} / {{ stats.lookups }} 次检索</div>
        <div>规划回退率<b>{{ ratio(stats.fallbacks,stats.modelAnswers+stats.fallbacks) }}</b>云端规划 {{ stats.modelAnswers }} · 回退 {{ stats.fallbacks }}</div>
      </div>
      <p>部分回答 {{ stats.partial }} 次 · 依据不足 {{ stats.insufficient }} 次 · 失败 {{ stats.failures }} 次 · 中断 {{ stats.interrupted }} 次 · 仅提示 {{ stats.requests-stats.failures-stats.interrupted-stats.answered-stats.partial-stats.insufficient }} 次</p>
      <small>有结果只说明找到候选攻略。未开启模型时，规则规划不计入回退率。下方展示最近 10 次调用记录。</small>
      <Trace v-for="t in stats.recent" :key="t.id" :trace="t" />
    </template>
  </details>
</template>
<style scoped>
.stats{font-size:14px;margin:12px 0}
.usage{padding:12px;background:var(--paper);border-left:3px solid var(--red)}
.usage b{font-size:15px}
button,summary{cursor:pointer;color:var(--red)}
button{float:right}
small{display:block;color:var(--quiet);margin:8px 0}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:8px;margin:12px 0}
.grid div{background:white;padding:12px;color:var(--quiet);font-size:13px}
b{display:block;font-size:21px;color:var(--ink);margin:4px 0}
</style>
