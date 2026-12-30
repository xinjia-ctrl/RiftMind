<script setup lang="ts">
import RatingControls from './RatingControls.vue'
import {computed} from 'vue'
import {counted,drillFor,formatMetric,matchFeedback,metricNames,type Plan} from './plan'
const props=defineProps<{plan:Plan;editable?:boolean}>()
const emit=defineEmits<{rate:[plan:Plan,id:string,value?:boolean]}>()
const stats=computed(()=>matchFeedback(props.plan))
const display=(n:number)=>counted(props.plan.metric)?n?'零阵亡':'有阵亡':formatMetric(props.plan.metric,n)
</script>

<template>
  <section class="ratings">
    <b>逐局自评 · 已执行 {{stats.executed}} / 已评价 {{stats.rated}} 场</b>
    <p v-if="!editable && !plan.recommendation">{{drillFor(plan)}}</p>
    <small v-if="editable">按本局实际情况选择，归档前可修改。未评价的对局不计入执行率，也不会改动待练清单打卡。</small>
    <div v-for="(row,i) in plan.results" :key="row.id" class="rating">
      <div>第 {{i+1}} 场 · {{new Date(row.started).toLocaleString('zh-CN')}} · {{display(row.value)}}</div>
      <RatingControls v-if="editable" :plan="plan" :row="row" @rate="(p,id,value)=>emit('rate',p,id,value)" />
      <b v-else>{{row.executed===undefined?'未评价':row.executed?'已执行':'未执行'}}</b>
    </div>
    <template v-if="stats.rated">
      <b>自评执行率 {{Math.round(100*stats.executed/stats.rated)}}% · {{metricNames[plan.metric]}}</b>
      <p>{{counted(plan.metric)?'达标场次':'分组平均'}}　已执行 {{stats.yes??'暂无'}} · 未执行 {{stats.no??'暂无'}}</p>
      <small>仅列出本轮观察结果，对局差异无法证明练习的因果效果。</small>
    </template>
  </section>
</template>

<style scoped>
.ratings{margin:12px 0;padding:14px;border-radius:10px;background:#edf4f1;color:var(--ink)}
.rating{display:flex;flex-wrap:wrap;gap:6px;align-items:center;justify-content:space-between;border-top:1px solid var(--line);padding:10px 0}
small{color:var(--quiet)}p{margin:5px 0}
</style>
