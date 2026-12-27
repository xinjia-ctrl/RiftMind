<script setup lang="ts">
import {computed,onUnmounted,ref,watch} from 'vue'
import type { Personal } from './personal'
import type { Context } from './coachContext'
import { capabilities,hero,standalone } from './data'
const props=defineProps<{personal?:Personal;context?:Context;question?:string;ids:string[];summary?:object;interval?:string}>()
const perspective=computed(()=>{
  const c=props.context
  return [c?.ally && '我方 '+hero(c.ally).name,c?.enemy && '对手 '+hero(c.enemy).name,
    c?.jungle && '敌方打野 '+hero(c.jungle).name].filter(Boolean).join(' · ')
})
type Answer={text:string;inputTokens:number;outputTokens:number;truncated:boolean;error:string}
const body=computed(()=>JSON.stringify({...props,ids:[...new Set(props.ids)].slice(0,4)}))
const answer=ref<Answer>()
const busy=ref(false)
const error=ref('')
let pending:AbortController|undefined
function reset(){
  pending?.abort()
  pending=undefined
  answer.value=undefined
  busy.value=false
  error.value=''
}
watch(body,reset)
onUnmounted(reset)
async function generate(){
  if(busy.value || answer.value) return
  const controller=new AbortController()
  pending=controller
  busy.value=true
  error.value=''
  try {
    const response=await fetch('/api/v1/deepseek',{method:'POST',signal:controller.signal,
      headers:{'Content-Type':'application/json','X-RiftMind-Cloud':'1'},body:body.value})
    if(!response.ok) throw new Error()
    const data:Answer=await response.json()
    if(pending!==controller) return
    if(data.error) error.value=data.error
    else if(data.text) answer.value=data
    else throw new Error()
  } catch {
    if(pending===controller) error.value='云端分析失败，请检查本地服务，原建议仍可查看。'
  } finally {
    if(pending===controller) busy.value=false
  }
}
</script>
<template>
  <section class="cloud" aria-live="polite">
    <small v-if="perspective">{{ perspective }} · {{ ids.length }} 条攻略</small>
    <template v-if="answer">
      <b>DeepSeek Flash · 云端建议</b>
      <p>{{ answer.text }}</p>
      <small v-if="answer.truncated">已到输出上限，回答可能不完整。 </small>
      <small v-if="answer.inputTokens>=0 && answer.outputTokens>=0">本次输入 {{ answer.inputTokens }} / 输出 {{ answer.outputTokens }} tokens</small>
    </template>
    <template v-else>
      <small v-if="standalone || capabilities?.deepseek===false">如需云端建议，请用 deepseek.command 启动服务。</small>
      <button v-else type="button" class="btn" :disabled="busy" @click="generate">{{ busy?'分析中…':'请 DeepSeek 分析' }}</button>
      <small>点击会将{{ personal?'上方个人摘要':summary?'本局区间、对局统计和历史汇总':'本条问题、上述英雄信息' }}及攻略片段发送至 DeepSeek，按用量计费。</small>
      <p v-if="error">{{ error }}</p>
    </template>
  </section>
</template>
<style scoped>
.cloud{margin:14px 0;padding:12px 0;border-top:1px solid #8884}
.cloud small{display:block;margin-top:6px;line-height:1.6}
.cloud p{white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.75}
</style>
