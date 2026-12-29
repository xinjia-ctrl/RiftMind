<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {investigate,windowsFor} from './investigation'
import {clock,type Report,type Roster} from './timeline'
import {goals,addGoal,unsaved} from './training'
import {hero} from './data'
import {metricNames} from './trainingMetrics'
const props=defineProps<{report:Report;game:{player:number;rival:number;roster:Roster;champion:string;role:string;deaths:number};titles:string[]}>()
const emit=defineEmits<{locate:[index:number]}>()
const options=computed(()=>windowsFor(props.report))
const selected=ref<number>()
watch(()=>props.report,()=>{selected.value=undefined})
const span=computed(()=>options.value.windows.find(w=>w.start.seconds===selected.value)??options.value.primary??options.value.windows[0])
const audit=computed(()=>span.value && investigate(props.report,props.game,span.value))
const task=computed(()=>audit.value?.practice)
const added=computed(()=>goals.value.some(g=>g.source==='review' && !g.done && g.ally===props.game.champion &&
  g.role===props.game.role && g.metric===task.value?.metric && g.text===task.value?.text))
function save(){
  if(!task.value || added.value) return
  return addGoal({id:crypto.randomUUID(),date:new Date().toLocaleDateString('zh-CN'),source:'review',
    ally:props.game.champion,enemy:'',role:props.game.role,metric:task.value.metric,topic:'其他',
    text:task.value.text,done:false,attempts:[]})
}
</script>
<template>
  <details v-if="audit" class="audit" :open="!!options.primary">
    <summary>关键时段调查 · {{ span===options.primary?'前期':'全场' }} {{ audit.minute.interval }} · 对位经济差下降 {{ audit.minute.drop }} 金</summary>
    <div class="switch">
      <label>切换时段
        <select :value="span.start.seconds" @change="selected=Number(($event.target as HTMLSelectElement).value)">
          <option v-for="w in options.windows" :key="w.start.seconds" :value="w.start.seconds">
            {{ clock(w.start.seconds) }}–{{ clock(w.end.seconds) }} · ↓{{ w.drop }} 金
          </option>
        </select>
      </label>
      <small>{{ span===options.primary?'前期重点区间内最大回落':'全场相邻采样按回落幅度排列' }}</small>
    </div>
    <p v-if="audit.minute.own!=null">本段你补了 {{ audit.minute.own }} 刀<template v-if="audit.minute.opponent!=null">，对手补了 {{ audit.minute.opponent }} 刀</template>。</p>
    <p v-if="audit.own.length">你参与的击杀 · {{ audit.own.map(t=>clock(t.seconds)+(t.kind==='KILL'?' 击杀':' 助攻')).join('、') }}</p>
    <p class="warning" v-if="!audit.deathsVerified || !audit.ownVerified || !audit.rivalVerified">
      {{ !audit.deathsVerified?'阵亡记录无法核对。':'' }}{{ !audit.ownVerified || !audit.rivalVerified?'双方击杀与助攻记录未完整核对，可能缺少事件。':'' }}
    </p>
    <h4>逐项核对</h4>
    <dl>
      <div v-for="f in audit.findings" :key="f.label">
        <dt>{{ f.label }} <small :class="{confirmed:f.status==='有记录'}">{{ f.status }}</small></dt>
        <dd>{{ f.detail }}</dd>
      </div>
    </dl>
    <button v-for="r in audit.resources" :key="r.index" class="event" type="button" @click="emit('locate',r.index)">
      {{ r.after?'随后 30 秒内':'区间内' }} · {{ titles[r.index] }}{{ r.credited?' · 有你的参与记录':'' }} ↗
    </button>
    <small>按秒统计，包含起点、不含终点。记录只说明事件发生，不能据此确定回落原因或各项金额。</small>
    <div v-if="task" class="practice">
      <b>下局练习<span v-if="task.metric"> · {{ metricNames[task.metric] }}</span></b>
      <p>{{ task.text }}</p>
      <button type="button" v-if="hero(game.champion)" :disabled="added" @click="save">{{ added?'已在待练列表':'加入本段练习 ＋' }}</button>
      <small v-if="unsaved" role="alert">本机训练记录保存失败。</small>
    </div>
  </details>
</template>
<style scoped>
.audit{background:var(--paper);border-left:3px solid var(--red);padding:14px 16px;margin:12px 0;line-height:1.55}
summary,h4,b{font-weight:700;color:var(--ink)}
summary,select,button{cursor:pointer}
.switch{display:flex;align-items:center;gap:8px 16px;flex-wrap:wrap;margin-top:14px}
select{font:inherit;font-size:14px;max-width:100%;color:var(--ink);background:white;border:1px solid var(--line);border-radius:6px;padding:6px}
p,h4,dl{margin:8px 0}
dl>div{display:grid;grid-template-columns:190px minmax(0,1fr);padding:9px 0;border-top:1px solid var(--line);gap:5px}
dt{font-weight:600;display:flex;align-items:baseline;gap:8px}
dt small{padding:1px 6px;background:#eae6dd;border-radius:4px}
.confirmed{background:#d9ece3;color:#215944}
dd{margin:0;font-size:14px}
small{font-size:13px;color:var(--quiet)}
.warning,.event{color:var(--red);font-size:14px}
.event{display:block;text-align:left;margin:6px 0;text-decoration:underline}
.practice{background:#fff9;padding:12px;border-radius:8px;margin-top:12px}
.practice button{color:var(--red);font-weight:bold}
.practice button:disabled{color:var(--quiet)}
@media(max-width:720px){dl>div{grid-template-columns:1fr}}
</style>
