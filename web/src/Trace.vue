<script lang="ts">
export type TraceData={
  id:string;outcome:string;totalMs:number;planMs:number;planner:string
  steps:{tool:string;lookupMs:number;retrieval:string;hits:number;answerMs:number;selection:string}[]
}
</script>
<script setup lang="ts">
defineProps<{trace:TraceData}>()
const mode=(s:string)=>s==='hybrid'?'混合检索':s==='keyword'?'关键词':s==='indexing'?'建库中 · 关键词':s
</script>
<template>
  <details class="trace">
    <summary>{{ trace.outcome }} · {{ trace.totalMs }} ms · {{ trace.steps.length }} 次调用　查看执行过程</summary>
    <p>{{ trace.planner }} · {{ trace.planMs }} ms　编号 {{ trace.id.slice(0,8) }}</p>
    <ol>
      <li v-for="(s,i) in trace.steps" :key="i">
        <b>{{ s.tool }}</b> · {{ mode(s.retrieval) }} {{ s.lookupMs }} ms · {{ s.hits<0?'检索失败':s.hits+' 条依据' }}
        <span v-if="s.hits>0"> · {{ s.selection }} {{ s.answerMs }} ms</span>
      </li>
    </ol>
  </details>
</template>
<style scoped>
.trace{font-size:13px;margin:8px 0;overflow-wrap:anywhere}
summary{cursor:pointer;color:var(--red)}
p{color:var(--quiet);margin-top:5px}
ol{padding-left:22px;margin:4px 0}
</style>
