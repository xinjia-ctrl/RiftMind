<script setup lang="ts">
import {computed,ref} from 'vue'
import FocusCard from './FocusCard.vue'
import TrainingComparison from './TrainingComparison.vue'
import {advance,demo,examples} from './demo'
import {groups,recommend,formatMetric,metricNames} from './plan'
defineEmits<{exit:[]}>()
const props=defineProps<{initial?:number}>()
const index=ref(props.initial??0)
const cases=ref(examples.map((_,i)=>demo(i)))
const current=computed(()=>cases.value[index.value])
const suggested=computed(()=>{
  const group=groups(current.value.rows)[0]
  return group && recommend(group)
})
const label=computed(()=>{
  const s=current.value
  if(s.archived)return '重新体验这个案例'
  if(s.plan)return s.plan.results.length===3?'归档本轮':'模拟第 '+(s.plan.results.length+1)+' 场训练'
  if(suggested.value)return '开始三场训练'
  return s.saved?'模拟下一场同英雄对局':'保存为下局提醒'
})
function reset(){cases.value[index.value]=demo(index.value)}
function next(){if(current.value.archived)reset();else advance(current.value)}
</script>
<template>
  <section class="demo">
    <div class="top">
      <div>
        <b>模拟战绩　/　上路 · 单双排</b>
        <h1>从这场比赛，找到下局练习</h1>
        <p>只在本页演示，退出后清空。不会写入真实画像或调用付费模型。</p>
      </div>
      <button @click="$emit('exit')">退出演示 ×</button>
    </div>
    <div class="cases">
      <button v-for="(item,i) in examples" :key="item.champion" :aria-pressed="index===i" @click="index=i">{{item.name}}</button>
      <button @click="reset">重置当前案例</button>
    </div>
    <FocusCard :key="index" :game="current.game" :report="current.blocked?undefined:current.report"
      demo error="模拟场景 · 时间线暂时不可用。" @retry="next">
      <div class="step" aria-live="polite">
        <template v-if="current.blocked">此前已有 2 场，本场等待时间线。</template>
        <template v-else-if="current.plan">
          <b>{{current.archived?'已归档':current.plan.results.length===3?'本轮完成':'三场训练'}} · {{metricNames[current.plan.metric]}}</b>
          <TrainingComparison :plan="current.plan"/>
        </template>
        <template v-else-if="suggested">
          <b>训练起点 · {{metricNames[suggested.metric]}}</b>
          <p>训练前 {{formatMetric(suggested.metric,suggested.baseline)}}，接下来只记录新开的三场有效对局。</p>
        </template>
        <template v-else>
          <b>{{current.saved?'提醒已保存 · ':''}}有效样本 {{current.rows.length}} / 3</b>
          <p>本场可以先练。再积累 {{3-current.rows.length}} 场上单纳尔的单双排，即可建立训练起点。</p>
        </template>
        <button v-if="!current.blocked" class="next-action" @click="next">{{label}} <span aria-hidden="true">→</span></button>
      </div>
    </FocusCard>
  </section>
</template>
<style scoped>
.demo{max-width:1120px;margin:28px auto}
.top,.cases{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.top{background:linear-gradient(90deg,#0f2335f7,#1026379e 55%,#10263755),url(./landscape.svg) center 50%/cover;color:white;border-radius:14px;padding:26px 30px}
.top b{font-size:13px;color:#ffe2a7}h1{margin:6px 0;font-size:clamp(23px,3vw,32px)}p{font-size:14px}
.top button{background:#1c3447;border:1px solid #ffffff80;color:white;padding:8px 13px;border-radius:6px}
.cases{justify-content:start;margin:20px 0 15px;gap:8px}.cases button{border-radius:6px;padding:7px 12px;font-size:14px}
.cases button[aria-pressed=true]{background:#203a49;color:white}.cases button:last-child{margin-left:auto;color:var(--teal)}
.step{margin-top:18px;padding-top:15px;border-top:1px solid var(--line)}
.step p{margin:6px 0;color:var(--quiet)}
@media(max-width:650px){.top{padding:20px}.cases{gap:6px}.cases button{font-size:13px;padding:6px 8px}.cases button:last-child{margin-left:0}}
</style>
