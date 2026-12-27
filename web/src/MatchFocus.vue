<script setup lang="ts">
import {computed} from 'vue'
import FocusCard from './FocusCard.vue'
import {focusFor,sampleIssue,type Game} from './focus'
import {exclusion,groups,metricNames,type Plan} from './plan'
import type {Report,Sample} from './timeline'

const props=defineProps<{
  game:Game;report?:Report;sample?:Sample;loading?:boolean;error?:string
  rows:Sample[];queue:number;plan?:Plan;canAsk:boolean;saveError?:boolean;busy:boolean
}>()
const emit=defineEmits<{save:[row:Sample];retry:[];locate:[index?:number];ask:[];training:[]}>()
const focus=computed(()=>props.report && focusFor(props.game,props.report))
const saved=computed(()=>props.rows.find(r=>r.id===props.game.id))
const count=computed(()=>groups(props.rows.filter(g=>!props.queue || props.queue===g.queue),props.game.champion)
  .find(g=>g.role===props.game.role)?.games.length??0)
const issue=computed(()=>props.sample && sampleIssue(props.sample,Date.now()))
const full=computed(()=>!saved.value && props.rows.length>=50 && props.game.started<=Math.min(...props.rows.map(r=>r.started)))
const reason=computed(()=>props.plan && props.sample && exclusion(props.plan,props.sample))
function save(){
  if(props.sample && focus.value?.action && !saved.value?.reminder && !full.value && !props.busy)
    emit('save',{...props.sample,reminder:focus.value.action,reminderMetric:focus.value.metric})
}
</script>

<template>
  <FocusCard :game="game" :report="report" :loading="loading" :error="error"
    @retry="emit('retry')" @locate="emit('locate',$event)">
    <div v-if="focus?.action && sample" class="practice" aria-live="polite">
      <b v-if="saved?.reminder">已保存下局提醒 · 仅本机</b>
      <small v-if="focus.metric && !plan">核对指标 · {{metricNames[focus.metric]}}</small>
      <small v-if="saveError" role="alert">本机记录读写失败，请检查浏览器存储。</small>
      <small v-else-if="full">本场超出画像保留的最近 50 场。</small>
      <template v-else>
        <small v-if="issue">{{issue}}，可保存提醒，本场不计入训练。</small>
        <small v-else-if="plan">本轮 · {{metricNames[plan.metric]}} · {{plan.results.length}}/3 场<br>{{reason || '保存后自动计入本轮'}}</small>
        <small v-else-if="count<3">同英雄同位置已有 {{count}} / 3 场有效样本。{{saved?'再积累 '+(3-count)+' 场即可开始训练。':'保存提醒会同时把本场加入画像。'}}</small>
        <small v-else>同英雄同位置已有 {{count}} 场有效样本，可以开始三场训练。</small>
        <button v-if="!saved?.reminder" class="next-action" :disabled="busy" @click="save">保存为下局提醒 <span aria-hidden="true">→</span></button>
        <button v-else class="next-action" @click="emit('training')">查看训练进度 <span aria-hidden="true">→</span></button>
      </template>
    </div>
    <button v-if="canAsk && report" class="ask" @click="emit('ask')">追问本局 →</button>
  </FocusCard>
</template>
<style scoped>
.practice{margin-top:20px;border-top:1px solid var(--line);padding-top:14px;font-size:14px}
.practice b{color:var(--teal)}
small{display:block;color:var(--quiet);font-size:13px;margin-top:4px}
.ask{color:var(--teal);font-weight:600;margin-top:14px}
</style>
