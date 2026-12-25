<script setup lang="ts">
import {agentEvents} from './agentEvents'
import {onUnmounted,ref,watch} from 'vue'
const props=defineProps<{snapshot:string;scope:string}>()
const question=ref('我最近为什么输？下一场优先练什么？')
const steps=ref<string[]>([])
const facts=ref<string[]>([])
type Report={comparison:string;caution:string;rows:{number:number;hero:string;win:boolean;deaths:number;timeline:string}[]}
const report=ref<Report>()
const answer=ref('')
const error=ref('')
const busy=ref(false)
const usage=ref<number[][]>([])
let pending:AbortController|undefined
function reset(){
  pending?.abort()
  pending=undefined
  steps.value=[]
  facts.value=[]
  report.value=undefined
  usage.value=[]
  answer.value=error.value=''
  busy.value=false
}
watch(()=>props.scope,reset)
watch(question,reset)
onUnmounted(reset)
async function ask(){
  if(busy.value || !question.value.trim()) return
  reset()
  const controller=new AbortController()
  pending=controller
  busy.value=true
  const timeout=setTimeout(()=>controller.abort('timeout'),110000)
  try {
    const response=await fetch('/api/v1/coach/agent',{method:'POST',signal:controller.signal,
      headers:{'Content-Type':'application/json','X-RiftMind-Cloud':'1'},
      body:JSON.stringify({question:question.value.trim(),snapshot:props.snapshot})})
    if(!response.ok || !response.body) throw Error()
    for await(const {type,data} of agentEvents(response.body)){
      if(pending!==controller) return
      switch(type){
        case 'step': steps.value.push(data); break
        case 'facts': facts.value.push(...data); break
        case 'report': report.value=data; break
        case 'usage': usage.value.push(data); break
        case 'error': error.value=data; return
        case 'done': answer.value=data; return
      }
    }
  } catch {
    if(pending===controller) error.value=controller.signal.reason==='timeout'?'复盘超时，已停止等待。':
      controller.signal.aborted?'已停止等待，已发送的请求仍可能计费。':'复盘未完成，请检查本地服务。'
  } finally {
    clearTimeout(timeout)
    if(pending===controller){busy.value=false;pending=undefined}
  }
}
</script>
<template>
  <section class="agent">
    <strong>智能复盘</strong>
    <p>分析本次查询中的召唤师峡谷对局。可指定一位自己使用的英雄，例如「我最近玩赵信为什么输？」</p>
    <form @submit.prevent="ask">
      <input v-model="question" aria-label="战绩复盘问题" maxlength="120" :disabled="busy">
      <button v-if="busy" class="btn" type="button" @click="pending?.abort()">停止等待</button>
      <button v-else class="btn primary" :disabled="!question.trim()">请 DeepSeek 复盘</button>
    </form>
    <small>点击后最多调用两次 DeepSeek，发送问题、选中对局的统计、最多两场时间线摘要及相关攻略。请勿在问题里填写账号或密钥。</small>
    <div v-if="steps.length" role="status">{{ steps.join(' → ') }}</div>
    <section v-if="report" class="report" aria-label="战绩核对">
      <b>{{ report.comparison }}</b>
      <div v-for="row in report.rows" :key="row.number" class="game">
        <strong>第{{ row.number }}场 · {{ row.hero }} · {{ row.win?'胜':'负' }} · 阵亡 {{ row.deaths }} 次</strong>
        <span>{{ row.timeline }}</span>
      </div>
      <small>{{ report.caution }}</small>
    </section>
    <details v-if="facts.length">
      <summary>查看 {{ facts.length }} 条依据</summary>
      <p v-for="(f,i) in facts" :key="i">{{ f }}</p>
    </details>
    <p v-if="error" role="alert">{{ error }}</p>
    <p class="answer" v-if="answer"><b>下局练习</b>　{{ answer }}</p>
    <small v-for="(u,i) in usage" :key="i">{{ i?'选练习':'规划' }} · {{ u.some(n=>n<0)?'用量未知':'输入 '+u[0]+' / 输出 '+u[1]+' tokens' }}</small>
  </section>
</template>
<style scoped>
.agent{padding:16px;background:#fff9;border-left:3px solid var(--red);margin:16px 0;line-height:1.65}
form{display:flex;gap:8px;flex-wrap:wrap}
input{flex:1 1 240px;min-width:0;background:white;border:1px solid var(--line);padding:10px}
small,[role=status]{display:block;color:var(--quiet);font-size:13px;margin-top:8px}
summary{cursor:pointer;color:var(--red);margin-top:10px}
p{margin:8px 0;overflow-wrap:anywhere}
.report{margin:14px 0;background:var(--paper);padding:12px 16px}
.game{display:flex;flex-wrap:wrap;justify-content:space-between;gap:4px 12px;padding:8px 0;border-bottom:1px solid var(--line);font-size:14px}
.answer{white-space:pre-wrap}
</style>
