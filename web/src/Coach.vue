<script setup lang="ts">
import {username} from './account.ts'
import CloudAdvice from './CloudAdvice.vue'
import { computed, nextTick, onUnmounted, reactive, ref } from 'vue'
import CoachStats from './CoachStats.vue'
import Trace,{type TraceData} from './Trace.vue'
import Training from './Training.vue'
import { hero,capabilities } from './data'
import {cloudTurn,type Context} from './coachContext'
type Source = { id: string; title: string; text: string; hero: string; other: string; kind: string }
const formats={SINGLE:'单项',LIST:'列举',COMPARE:'对比',EXPLAIN:'解释'}
type Part = { query?:{format:keyof typeof formats;rewritten:string}; tool: string; text: string; mode: string; retrieval: string; sources: Source[] }
type Summary = {text:string;ids:string[];inputTokens:number;outputTokens:number;ms:number}
type Turn = { summary?:Summary; id:number; cloud?:ReturnType<typeof cloudTurn>; trace?:TraceData; plan?: { mode: string; steps: string[] }; question: string; parts: Part[]; notice: string }
const emit = defineEmits<{ detail: [id:string,tab:number]; battle: [a:string,b:string] }>()
const turns = ref<Turn[]>([])
const context = ref<Context>({})
const input = ref('')
const busy = ref(false)
const synthesize = ref(false)
const log = ref<HTMLElement>()
const examples = computed(() => context.value.pair?.length && !context.value.ally
  ? ['那出装呢？','那符文呢？','那团战呢？']
  : context.value.enemy
  ? ['三级后怎么打？','那六级后呢？','盲僧来抓怎么办？','换边看开局']
  : ['纳尔打青钢影，三级和六级怎么换血？出装呢？','蒙多建议 Ban 谁？','纳尔和兰博谁更适合打团？'])
let turnId=0
let pending: AbortController | undefined
function clear() {
  pending?.abort()
  pending = undefined
  busy.value = false
  input.value = ''
  turns.value = []
  context.value = {}
}
onUnmounted(clear)
async function scroll() {
  await nextTick()
  if (log.value) log.value.scrollTop = log.value.scrollHeight
}
async function ask(text: string) {
  const question = text.trim()
  if (!question || busy.value) return
  const turn = reactive<Turn>({ id:++turnId, question, parts: [], notice: '' })
  turns.value = [...turns.value.slice(-19), turn]
  input.value = ''
  busy.value = true
  scroll()
  const controller = new AbortController()
  pending = controller
  const timer = setTimeout(() => controller.abort(), 60000)
  let next = context.value
  let finished = false
  try {
    const response = await fetch('/api/v1/coach', {
      method:'POST', headers:{'Content-Type':'application/json',...(capabilities.value?.deepseek?{'X-RiftMind-Cloud':'1'}:{}),
        ...(capabilities.value?.deepseek && synthesize.value?{'X-RiftMind-Synthesize':'1'}:{})},
      body:JSON.stringify({ question, context: context.value }), signal:controller.signal,
    })
    if (!response.ok || !response.body) throw Error()
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    while (!finished) {
      const { value, done } = await reader.read()
      if (pending !== controller) return
      if (done) break
      buffer += decoder.decode(value,{stream:true})
      let end
      while ((end = buffer.indexOf('\n\n')) >= 0) {
        const [type, line] = buffer.slice(0,end).split('\n')
        buffer = buffer.slice(end+2)
        const data = JSON.parse(line.slice(6))
        const part = turn.parts.at(-1)
        switch(type.slice(7)) {
          case 'summary': turn.summary=data; break
          case 'trace': turn.trace=data; break
          case 'plan': turn.plan = data; break
          case 'context': next = data; break
          case 'notice': turn.notice += data; break
          case 'tool': turn.parts.push({tool:data,text:'',sources:[],mode:'',retrieval:''}); break
          case 'query': part!.query = data; break
          case 'sources': part!.sources = data; break
          case 'retrieval': part!.retrieval = data; break
          case 'delta': part!.text += data; break
          case 'extract': part!.text = data; break
          case 'mode': part!.mode = data; break
          case 'done':
            finished = true
            context.value = next
            if (turn.trace?.outcome==='已回答') turn.cloud = cloudTurn(next,turn.parts)
            break
          case 'failure': throw Error()
        }
      }
      scroll()
    }
    if (!finished) throw Error()
  } catch {
    turn.notice = controller.signal.aborted ? '回答已停止。' : '本次回答未完成，请检查本地服务或简化问题后再试。'
  } finally {
    clearTimeout(timer)
    if (pending === controller) {
      pending = undefined
      busy.value = false
      scroll()
    }
  }
}
function open(s:Source) {
  if (s.kind === '对线') emit('battle',s.hero,s.other)
  else emit('detail',s.hero,['出装','符文','加点'].includes(s.kind) ? 1 : 0)
}
</script>

<template>
  <section class="coach">
    <div class="toolbar">
      <span v-if="context.ally">我方 · {{ hero(context.ally).name }}</span>
      <span v-if="context.enemy">对手 · {{ hero(context.enemy).name }}</span>
      <span v-if="context.jungle">敌方打野 · {{ hero(context.jungle).name }}</span>
      <span v-if="context.pair?.length">对比 · {{ context.pair.map(id=>hero(id).name).join(' / ') }}</span>
      <span v-if="!context.ally && !context.jungle && !context.pair?.length">攻略版本 16.24.1</span>
      <button @click="clear">新对话</button>
    </div>
    <div class="thread" ref="log">
      <div class="intro" v-if="!turns.length">
        <h2>你玩谁，对面是谁？</h2>
        <p>先聊这局怎么打，再追问换血、出装或防抓。回答取自已收录的攻略。</p>
      </div>
      <article v-for="t in turns" :key="t.id">
        <h3>{{ t.question }}</h3>
        <small v-if="t.plan?.steps.length">{{ t.plan.mode }}　{{ t.plan.steps.join(' → ') }}</small>
        <p v-if="t.notice" role="status"><strong v-if="t.trace?.outcome==='部分回答' || t.trace?.outcome==='依据不足'">{{ t.trace.outcome }} · </strong>{{ t.notice }}</p>
        <div v-if="t.summary" class="reply">
          <b>DeepSeek 综合建议</b>
          <p>{{ t.summary.text }}</p>
          <small>{{ t.summary.ms }} ms <template v-if="t.summary.inputTokens>=0 && t.summary.outputTokens>=0"> · 输入 {{ t.summary.inputTokens }} / 输出 {{ t.summary.outputTokens }} tokens</template></small>
        </div>
        <div class="reply" v-for="p in t.parts" :key="p.tool">
          <small>{{ p.tool }}　{{ p.mode }}{{ p.retrieval === 'hybrid' ? ' · 混合检索' : '' }}</small>
          <details v-if="p.query">
            <summary>查看问题理解 · {{formats[p.query.format]}}</summary>
            <small>检索问题　{{p.query.rewritten}}</small>
          </details>
          <details v-if="t.summary"><summary>查看本地回答</summary><p>{{ p.text }}</p></details>
          <p v-else-if="p.text">{{ p.text }}</p>
          <details v-if="p.mode">
            <summary>查看检索依据（{{ p.sources.length }}）</summary>
            <div v-for="(s,i) in p.sources" :key="s.id" class="ref">
              <b><template v-if="t.summary?.ids.includes(s.id)">[{{ t.summary.ids.indexOf(s.id)+1 }}] </template><template v-else-if="p.query?.format==='COMPARE'">[{{ i+1 }}] </template>{{ s.title }}</b>
              <p>{{ s.text }}</p>
              <button @click="open(s)">{{ s.kind === '对线' ? '对线原文' : '英雄攻略' }} ↗</button>
            </div>
          </details>
        </div>
        <Trace v-if="t.trace" :trace="t.trace" />
        <CloudAdvice v-if="!t.summary && t.cloud?.ids.length" :question="t.question"
          :ids="t.cloud.ids" :context="t.cloud.context" />
      </article>
      <small v-if="busy" role="status">正在查找和整理攻略…</small>
    </div>
    <template v-if="capabilities?.deepseek">
      <label><input type="checkbox" v-model="synthesize" :disabled="busy"> 自动生成 DeepSeek 综合建议</label>
      <small>发送问题或点击示例时，云端规划最多一次，包含本轮问题和英雄视角。开启综合建议后额外发送问题和最多四条攻略，最多再调用一次，按用量计费。请勿输入密钥或个人信息。</small>
    </template>
    <small v-else-if="capabilities?.localCoach">本机 Qwen 辅助规划，服务不可用时自动使用规则。</small>
    <small v-else>当前使用规则规划。运行 deepseek.command 可启用云端查询理解。</small>
    <div class="suggestions">
      <button v-for="q in examples" :key="q" :disabled="busy" @click="ask(q)">{{ q }}</button>
    </div>
    <form @submit.prevent="ask(input)">
      <textarea v-model="input" maxlength="120" rows="2" placeholder="输入英雄和问题，回车发送" aria-label="对线问题"
        @keydown.enter.exact="if (!$event.isComposing) { $event.preventDefault(); ask(input) }"></textarea>
      <button v-if="busy" class="btn" type="button" @click="pending?.abort()">停止</button>
      <button v-else class="btn primary" :disabled="!input.trim()">发送</button>
    </form>
    <small>对话刷新后清空。训练记录只在本机匹配。</small>
    <CoachStats v-if="!username" :busy="busy" />
    <Training :ally="context.ally ?? undefined" :enemy="context.enemy ?? undefined" />
  </section>
</template>

<style scoped>
.coach{max-width:840px;margin:auto}
.toolbar,.suggestions,form{display:flex;align-items:center;gap:10px 18px;flex-wrap:wrap}
.toolbar{border-block:1px solid var(--line);padding:12px 0;font-size:14px}
.coach>label{display:block;margin:10px 0;font-size:14px}
.coach>label input{width:auto;vertical-align:middle}
.toolbar button{margin-left:auto;color:var(--red)}
.thread{max-height:48dvh;overflow:auto;padding:12px 8px 16px 0;overflow-wrap:anywhere}
.intro{padding:7vh 0;text-align:center}
.intro p,small,.suggestions{font-size:14px;color:var(--quiet)}
article{margin:12px 0 24px}
h3{font-size:16px;background:#edece7;border-radius:5px;padding:9px 14px;width:fit-content;margin:0 0 14px auto}
.reply{border-left:2px solid var(--red);padding-left:14px;margin:16px 0}
.reply p{white-space:pre-wrap;margin:5px 0;line-height:1.8}
summary,.ref button{cursor:pointer;font-size:13px;color:var(--red)}
.ref{font-size:14px;border-top:1px solid var(--line);padding:10px 0}
form{background:white;border:1px solid var(--line);padding:12px;border-radius:5px;margin:12px 0}
form:focus-within{border-color:var(--ink)}
textarea{flex:1;min-width:0;border:none;outline:0;resize:vertical;font:inherit}
button:disabled{opacity:.55;cursor:default}
</style>
