<script setup lang="ts">
import {username} from './account.ts'
import {ref,computed,watch,onUnmounted,nextTick} from 'vue'
import {hero,capabilities} from './data'
import {matchNumber,saveConversation,type Conversation,type Turn} from './conversations'
const emit=defineEmits<{saved:[]}>()
const notice=ref('')
const saving=ref(false)
let generation=0
const props=defineProps<{account:string;snapshot:string;games:{id:string;player:number;mapId:number;champion:string}[]}>()
const games=computed(()=>props.games.map((g,i)=>({...g,number:i+1})).filter(g=>g.mapId===11))
const number=ref(games.value[0]?.number)
const question=ref('')
const turns=ref<Turn[]>([])
const clarifyCloud=ref(false)
const fromOverview=ref(false)
const eventChoice=/^第(\d+)次(.+?)（/
function choose(turn:Turn,choice:string){
  if(busy.value || saving.value)return
  const event=eventChoice.exec(choice)
  if(!event){question.value=choice;return}
  // Keep the user's question, including counterfactuals. The server rechecks the ordinal.
  const selected={topic:event[2],ordinal:Number(event[1])}
  question.value=turn.question.replace(/第(?:[0-9]+|[一二三四五六七八九十两])(?:条|只|波|次|个)|最后一?[条只次波个]?|首次|首条/g,'')
  if(!question.value.trim())question.value=choice
  return ask(clarifyCloud.value,selected)
}
const busy=ref(false)
const error=ref('')
const box=ref<HTMLInputElement>()
let pending:AbortController|undefined
function clear(){
  generation++
  clarifyCloud.value=false
  fromOverview.value=false
  notice.value=''
  saving.value=false
  pending?.abort()
  pending=undefined
  busy.value=false
  turns.value=[]
  question.value=error.value=''
}
watch(number,clear,{flush:'sync'})
onUnmounted(clear)
async function focus(n:number,overview=false){
  if(n!==number.value && (busy.value || saving.value)) return
  if(n!==number.value && (turns.value.length || question.value) && !confirm('切换场次将清除当前未保存的对话，继续吗？')) return
  number.value=n
  fromOverview.value=overview
  await nextTick()
  box.value?.focus()
}
function resume(row:Conversation){
  const n=matchNumber(row,props.account,props.games)
  if(!n || busy.value || saving.value) return
  if((turns.value.length || question.value) && !confirm('用保存的记录替换当前对话？未保存的内容会丢失。')) return
  clear()
  number.value=n
  turns.value=row.turns.slice(-6)
  notice.value='已恢复，未发起模型请求。'
  void focus(n)
}
async function save(){
  if(busy.value || saving.value || !turns.value.length) return
  const token=generation
  saving.value=true
  try{
    await saveConversation(props.account,props.games[number.value-1],turns.value)
    if(token===generation){ notice.value='已保存，可在已保存的单局追问中查看。';emit('saved') }
  }catch{ if(token===generation) notice.value='保存失败，请检查浏览器存储权限和空间。' }
  finally{ if(token===generation) saving.value=false }
}
defineExpose({focus,resume})
async function ask(cloud=false,selected?:Turn['anchor']){
  notice.value=''
  const q=question.value.trim()
  if(!q || busy.value || saving.value) return
  const controller=new AbortController()
  pending=controller
  busy.value=true
  error.value=''
  const timeout=setTimeout(()=>controller.abort(),46000)
  try {
    const last=turns.value.at(-1)
    const choice=last?.choices[0]?.match(/^第1次(.+?)（/)
    const previous=selected ?? (fromOverview.value?{topic:'整局',ordinal:0}:last?.anchor) ?? (choice && /第.+[次波条只个]/.test(q)?{topic:choice[1],ordinal:1}:undefined)
    const history=cloud?turns.value.filter(t=>t.model && !t.model.error).slice(-3).map(t=>t.question):[]
    const res=await fetch('/api/v1/coach/follow-up',{method:'POST',signal:controller.signal,
      headers:{'Content-Type':'application/json',...(cloud?{'X-RiftMind-Cloud':'1'}:{})},
      body:JSON.stringify({snapshot:props.snapshot,number:number.value,question:q,previous,cloud,history})})
    if(!res.ok) throw Error()
    const data=await res.json()
    if(pending!==controller) return
    fromOverview.value=false
    clarifyCloud.value=cloud && !data.anchor && !!data.choices?.length
    turns.value=[...turns.value.slice(-5),{...data,question:q}]
    question.value=''
  }catch{
    if(pending===controller) error.value='追问未完成，请检查服务。已发送的云端请求可能计费。'
  }finally{
    clearTimeout(timeout)
    if(pending===controller){pending=undefined;busy.value=false}
  }
}
</script>
<template>
<section class="follow" aria-label="单局追问">
  <strong>单局追问</strong>
  <select v-model="number" aria-label="追问场次">
    <option v-for="g in games" :key="g.number" :value="g.number">第{{g.number}}场 · {{hero(g.champion)?.name || g.champion}}</option>
  </select>
  <button v-if="turns.length || busy" @click="clear">清空对话</button>
  <button v-if="turns.length" type="button" :disabled="busy || saving" @click="save">{{saving?'保存中…':'保存这份对话'}}</button>
  <small v-if="notice" role="status">{{notice}}</small>
  <small>切换场次清空当前对话。手动保存会在{{username?'当前训练账号':'本浏览器'}}记录账号、场次和最近 6 轮问答，包括云端解读。默认查本地时间线，缺少缓存时请求 Riot。</small>
  <small v-if="fromOverview">已关联第{{number}}场复盘提到的资源事件，可直接问「那波该不该接？」或指定资源名称。</small>
  <div aria-live="polite">
    <article v-for="(t,i) in turns" :key="i">
      <b>{{t.question}}</b>
      <p>{{t.title}}</p>
      <p v-for="fact in t.facts" :key="fact">{{fact}}</p>
      <p>{{t.advice}}</p>
      <p v-if="t.model">DeepSeek · {{t.model.error || t.model.text}} {{t.model.truncated?'（输出截断）':''}}</p>
      <template v-if="i===turns.length-1">
        <button v-for="c in t.choices" :key="c" type="button" :disabled="busy || saving" @click="choose(t,c)">
          {{c}}<template v-if="eventChoice.test(c)"> · {{clarifyCloud?'DeepSeek 解读（最多 1 次）':'直接查时间线'}}</template>
        </button>
      </template>
    </article>
  </div>
  <button v-for="c in ['这局表现如何？','首次阵亡','那波先锋团呢？','10分钟补刀和经济','如果当时不去呢？']" :key="c" :disabled="busy" @click="question=c">{{c}}</button>
  <form @submit.prevent="ask()">
    <input ref="box" v-model="question" maxlength="120" aria-label="单局追问内容" placeholder="例如：第二条小龙是谁拿的？" :disabled="busy">
    <button class="btn primary" :disabled="busy || !question.trim()">{{busy?'查询中…':'查时间线 · 不调用 AI'}}</button>
    <button v-if="capabilities?.deepseek!==false" type="button" class="btn" :disabled="busy || !question.trim()" @click="ask(true)">DeepSeek 解读 · 最多 1 次</button>
  </form>
  <small v-if="capabilities?.deepseek!==false">解读最多调用 1 次 DeepSeek，发送本次问题、当前事件摘要和最多 3 条此前成功解读的问题。请勿填写账号或密钥。</small>
  <p role="alert" v-if="error">{{error}}</p>
</section>
</template>
<style scoped>
.follow{font-size:16px;line-height:1.75;margin-top:20px;border-top:1px solid var(--line);padding-top:12px}
select,button{font-size:15px;margin:5px 8px 5px 0}
select{margin-left:12px}
button:not(.btn){color:var(--red)}
article{background:var(--paper);padding:10px;margin:8px 0;overflow-wrap:anywhere}
b{color:#225d56}
small{display:block;color:var(--quiet)}
form{display:flex;gap:6px;flex-wrap:wrap}
input{min-width:0;flex:1 1 220px;padding:8px;border:1px solid var(--line)}
</style>
