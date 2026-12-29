<script setup lang="ts">
import {username} from './account.ts'
import {ref,watch,onUnmounted} from 'vue'
import {hero} from './data'
import {listConversations,matchNumber,removeConversation,type Conversation} from './conversations'
const props=defineProps<{account:string;games:{id:string;champion:string;player:number;mapId:number}[]}>()
const emit=defineEmits<{resume:[row:Conversation]}>()
const rows=ref<Conversation[]>([])
const status=ref('')
const opened=ref(false)
let generation=0
async function refresh(){
  if(!opened.value) return
  const token=++generation
  status.value='读取中…'
  try{
    const result=await listConversations(props.account)
    if(token!==generation) return
    rows.value=result
    status.value=result.length?'':'当前账号还没有保存的追问。'
  }catch{if(token===generation) status.value='无法读取会话记录。'}
}
function reset(){ generation++; rows.value=[]; status.value='' }
watch(()=>props.account,()=>{reset(); opened.value=false},{flush:'sync'})
onUnmounted(reset)
function toggle(e:Event){
  opened.value=(e.target as HTMLDetailsElement).open
  if(opened.value) void refresh()
  else reset()
}
async function remove(row:Conversation){
  if(!confirm('删除这份追问记录？删除后无法恢复。')) return
  const token=generation
  try{
    await removeConversation(props.account,row.id)
    if(token===generation) await refresh()
  }catch{if(token===generation) status.value='删除失败，请重试。'}
}
defineExpose({refresh})
</script>
<template>
  <details class="saved" :open="opened" @toggle="toggle">
    <summary>已保存的单局追问 · {{username?'当前账号':'本浏览器'}}</summary>
    <small>按输入的 Riot ID 显示。查询战绩后，与当前列表匹配的对局可以继续追问。</small>
    <p role="status">{{status}}</p>
    <details v-for="row in rows" :key="row.id">
      <summary>{{hero(row.champion)?.name || row.champion}} · {{new Date(row.time).toLocaleString()}} · {{row.turns.length}} 轮 · {{row.turns[0]?.question}}</summary>
      <article v-for="(turn,i) in row.turns" :key="i">
        <strong>{{turn.question}}</strong> · {{turn.title}}
        <div v-for="fact in turn.facts" :key="fact">{{fact}}</div>
        <div>{{turn.advice}}</div>
        <div v-if="turn.model">DeepSeek · {{turn.model.error || turn.model.text}}</div>
      </article>
      <button v-if="matchNumber(row,account,games)" type="button" @click="emit('resume',row)">恢复并继续追问</button>
      <small v-else>当前列表没有匹配的场次，仅可回看。</small>
      <button type="button" @click="remove(row)">删除这份记录</button>
    </details>
  </details>
</template>
<style scoped>
.saved{margin:12px 0;font-size:14px;overflow-wrap:anywhere;line-height:1.7}
summary,button{color:var(--red);cursor:pointer}
details details,article{background:var(--paper);margin:8px 0;padding:10px}
article{background:white}
small{color:var(--quiet)}
button{margin-right:16px}
</style>
