<script setup lang="ts">
import CloudAdvice from './CloudAdvice.vue'
import {computed,ref,watch,onUnmounted} from 'vue'
import {patchNote,evidence,type ReviewGame,type Report,type Sample} from './timeline'
import {hero} from './data'
import {addGoal,goals,unsaved} from './training'
type Result={mode:string;patch:string;tools:string[];advice:{title:string;action:string;retrieval:string;
  source:{kind:string;id:string;title:string;text:string}}}
const props=defineProps<{game:ReviewGame;report:Report;samples:Sample[]}>()
const facts=computed(()=>evidence(props.game,props.report,props.samples))
const summary=computed(()=>facts.value.summary)
const request=computed(()=>JSON.stringify({...summary.value,
  opponent:hero(props.game.opponent)?props.game.opponent:''}))
const result=ref<Result>()
const busy=ref(false)
const error=ref(false)
let pending:AbortController|undefined
function reset() {
  pending?.abort()
  pending=undefined
  result.value=undefined
  busy.value=error.value=false
}
watch(request,reset)
onUnmounted(reset)
async function generate() {
  if (busy.value || result.value) return
  reset()
  busy.value=true
  const controller=new AbortController()
  pending=controller
  const timer=setTimeout(()=>controller.abort(),30000)
  try {
    const response=await fetch('/api/v1/coach/review',{method:'POST',headers:{'Content-Type':'application/json'},
      body:request.value,signal:controller.signal})
    if (!response.ok) throw Error()
    const data=await response.json()
    if (controller===pending) result.value=data
  } catch {
    if (controller===pending) error.value=true
  } finally {
    clearTimeout(timer)
    if (controller===pending) busy.value=false
  }
}
defineExpose({generate,busy,result,error})
const added=computed(()=>goals.value.some(g=>!g.done && g.source==='review' && g.role===props.game.role && !g.enemy && g.ally===props.game.champion && g.text===result.value?.advice.action))
function save() {
  if (added.value || !result.value) return
  return addGoal({id:crypto.randomUUID(),date:new Date().toLocaleDateString('zh-CN'),
    source:'review',role:props.game.role,ally:props.game.champion,enemy:'',topic:result.value.advice.source.kind==='团战'?'团战':'其他',
    text:result.value.advice.action,done:false,attempts:[]})
}
</script>

<template>
  <div class="coach-review">
    <button v-if="!result" class="btn primary" :disabled="busy" @click="generate">
      {{ busy?'正在匹配攻略…':error?'重新生成':'生成深度复盘' }}
    </button>
    <small v-if="error" role="alert">暂时无法匹配攻略，原始时间线仍可查看。</small>
    <template v-if="result">
      <small>{{ result.mode }} · 已查阅 {{ result.tools.join('、') }} · {{ result.advice.retrieval==='hybrid'?'混合检索':'关键词检索' }}</small>
      <h3>{{ facts.interval }} · {{ result.advice.title }}</h3>
      <p v-if="patchNote(game.gamePatch,result.patch)" role="note">{{ patchNote(game.gamePatch,result.patch) }}</p>
      <p v-if="summary.drop">这段时间相对对位的经济差下降 {{ summary.drop }} 金<span v-if="summary.csChange!=null">，补刀差变化 {{ summary.csChange>0?'+':'' }}{{ summary.csChange }} 刀</span>。</p>
      <p v-else>采样点未显示可比较的经济下滑，回看前期事件。</p>
      <p>这段时间你阵亡 {{ summary.windowDeaths }} 次，敌方拿下 {{ summary.enemyObjectives }} 个史诗野怪。事件先后不能证明因果关系。</p>
      <p v-if="summary.previous">此前画像中同英雄、同位置的 {{ summary.previous }} 场里，有 {{ summary.previousEarly }} 场在 10 分钟前阵亡。本场{{ summary.early?'在 10 分钟前有阵亡':'前 10 分钟零阵亡' }}。</p>
      <small v-else>暂无本局之前的同英雄、同位置样本，本次只分析单局。</small>
      <details>
        <summary>攻略依据 · {{ result.advice.source.title }} · {{ result.patch }}</summary>
        <p>{{ result.advice.source.text }}</p>
      </details>
      <p><b>下局练习</b>　{{ result.advice.action }}</p>
      <CloudAdvice :ids="[result.advice.source.id]" :summary="summary" :interval="facts.interval" />
      <button :disabled="added" @click="save">{{ added?'已在待练列表':'加入训练目标 ＋' }}</button>
      <small v-if="unsaved">本机训练记录保存失败。</small>
    </template>
  </div>
</template>
<style scoped>
.coach-review{margin:16px 0;padding:16px;background:var(--paper);border:1px solid var(--line)}
h3,p,details{margin:8px 0}
small{display:block;color:var(--quiet)}
summary,button:not(.btn){color:var(--red);cursor:pointer}
</style>
