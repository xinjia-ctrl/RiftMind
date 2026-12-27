<script setup lang="ts">
import {computed} from 'vue'
import {average,counted,formatMetric,type Plan} from './plan'
const props=defineProps<{plan:Plan}>()
const after=computed(()=>props.plan.results.length===3?average(props.plan.metric,props.plan.results.map(r=>r.value)):null)
const change=computed(()=>after.value===props.plan.baseline?'持平':after.value!>props.plan.baseline?'提高':'下降')
function display(n?:number){
  if(n==null)return '—'
  return counted(props.plan.metric)?n?'零阵亡':'有阵亡':formatMetric(props.plan.metric,n)
}
</script>
<template>
  <div class="compare">
    <div class="track" :aria-label="'已记录 '+plan.results.length+' 场'">
      <i v-for="n in 3" :key="n" :class="{done:n<=plan.results.length}"></i>
    </div>
    <table>
      <thead><tr><th>场次</th><th>训练前</th><th>训练后</th></tr></thead>
      <tbody><tr v-for="n in 3" :key="n">
        <td>第 {{n}} 场</td><td>{{display(plan.before?.[n-1])}}</td>
        <td>{{display(plan.results[n-1]?.value)}}</td>
      </tr></tbody>
    </table>
    <small v-if="!plan.before">旧版计划仅保留训练前汇总。</small>
    <p v-if="after!=null" role="status"><strong>{{formatMetric(plan.metric,plan.baseline)}} → {{formatMetric(plan.metric,after)}} · {{change}}</strong>
      <small>仅比较两组三场，结果不代表长期水平，也不能证明训练效果。</small></p>
    <small v-else>训练前 {{formatMetric(plan.metric,plan.baseline)}} · 本轮已记录 {{plan.results.length}}/3 场</small>
  </div>
</template>
<style scoped>
.compare{margin:12px 0;font-size:14px;font-variant-numeric:tabular-nums}
.track{display:flex;gap:5px}.track i{height:5px;border-radius:4px;background:#e4e9e6;flex:1}.track .done{background:var(--teal)}
table{width:100%;border-collapse:collapse;margin:8px 0 12px}
td,th{text-align:right;border-bottom:1px solid var(--line);padding:6px 0}
td:first-child,th:first-child{text-align:left}th,small{font-size:13px;color:var(--quiet);font-weight:400}
strong,small{display:block}strong{font-size:19px;color:var(--teal);margin-bottom:5px}
</style>
