<script setup lang="ts">
import {computed} from 'vue'
import {hero} from './data'
import {drillFor,metricNames,positions,type Plan} from './plan'
import type {Game} from './focus'
import {roundState,resultFor} from './journey'
import RatingControls from './RatingControls.vue'
const props=defineProps<{plan:Plan;games:Game[];selected?:Game;training:boolean;busy:boolean;issue?:boolean}>()
const emit=defineEmits<{open:[id:string];training:[];rate:[plan:Plan,id:string,value?:boolean]}>()
const progress=computed(()=>roundState(props.plan,props.games))
const current=computed(()=>props.selected && resultFor(props.plan,props.selected))
</script>
<template>
  <section class="round" aria-label="当前三场计划">
    <header>
      <b>{{hero(plan.champion)?.name||plan.champion}} · {{positions[plan.role]}}　{{metricNames[plan.metric]}}</b>
      <span>已记录 {{plan.results.length}}/3 · {{progress.label}}</span>
    </header>
    <p>{{drillFor(plan)}}</p>
    <div v-if="progress.rows.length" class="matches">
      <template v-for="r in progress.rows" :key="r.number">
        <button v-if="r.game" :disabled="busy" :aria-current="!training && r.game.id===selected?.id?'true':undefined"
          @click="emit('open',r.game.id)">回看第 {{r.number}} 场 · {{r.rated?'已自评':'待自评'}}</button>
        <small v-else>第 {{r.number}} 场 · 不在本次战绩中</small>
      </template>
    </div>
    <div v-if="!training" class="actions">
      <template v-if="current">
        <b>本局执行情况</b>
        <RatingControls :plan="plan" :row="current" @rate="(p,id,value)=>emit('rate',p,id,value)" />
        <small v-if="issue" role="alert">未保存，请核对最新进度后重试。</small>
      </template>
      <button @click="emit('training')">进入训练中心 →</button>
    </div>
  </section>
</template>
<style scoped>
.round{margin:18px 0;padding:16px 20px;border-radius:12px;border:1px solid #c8ded6;background:#edf5f1;font-size:14px}
header,.matches,.actions{display:flex;align-items:center;flex-wrap:wrap;gap:8px 14px}
header{justify-content:space-between;color:var(--teal)}
p{margin:8px 0}
button{color:var(--teal);font-weight:600}
.matches button{padding:5px 10px;background:white;border:1px solid #c4dbd3;border-radius:7px}
.matches button[aria-current=true]{background:var(--teal);color:white}
small{color:var(--quiet)}
.actions{margin-top:10px}.actions>button{margin-left:auto}
</style>
