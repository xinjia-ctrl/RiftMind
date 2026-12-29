<script setup lang="ts">
import {username} from './account.ts'
import Practice from './Practice.vue'
import { computed, ref, watch } from 'vue'
import { catalog, hero } from './data'
import { addGoal, replaceGoal, conflict, type Goal, goals, reminders, topics, unsaved } from './training'
import { feedbackSummary } from './practice'
const props = defineProps<{ ally?:string; enemy?:string }>()
const own = ref('')
const vs = ref('')
const topic = ref(topics[0])
const note = ref('')
const editing = ref<Goal>()
const history = ref(false)
const roster = computed(() => [...catalog.value.heroes].sort((a,b) => a.name.localeCompare(b.name,'zh-CN')))
const pending = computed(() => goals.value.filter(g => !g.done))
const visible = computed(() => history.value ? goals.value : pending.value)
const feedback = computed(() => feedbackSummary(goals.value))
const frequent = computed(() => {
  const counts = new Map<string,number>()
  for (const g of pending.value) {
    if (own.value && own.value !== g.ally) continue
    counts.set(g.topic,(counts.get(g.topic) || 0)+1)
  }
  return [...counts].sort((a,b) => b[1]-a[1]).filter(x => x[1]>=2)[0]
})
function reset() {
  editing.value=undefined
  note.value=''
  own.value = props.ally || ''
  vs.value = props.enemy || ''
  topic.value = topics[0]
}
watch(() => [props.ally,props.enemy], () => {
  if (!editing.value && !note.value.trim()) reset()
}, { immediate:true })
async function save() {
  if (!own.value || own.value === vs.value || !note.value.trim()) return
  const fields = {ally:own.value,enemy:vs.value,topic:topic.value,text:note.value.trim()}
  const row=editing.value
  if(row){
    const changed=row.ally!==fields.ally || row.enemy!==fields.enemy ||
      row.topic!==fields.topic || row.text!==fields.text
    if(changed && row.attempts.length && !confirm('修改目标会清空这项目标的自评，继续吗？'))return
    if(changed && !await replaceGoal(row,{...row,...fields,attempts:[],source:'manual',
      id:row.source==='review'?crypto.randomUUID():row.id,role:undefined,metric:undefined}))return
  }else if(!await addGoal({...fields,id:crypto.randomUUID(),date:new Date().toLocaleDateString('zh-CN'),
    done:false,source:'manual',attempts:[]}))return
  reset()
}
async function remove(row:Goal) {
  if (!confirm('删除这条训练记录及其自评？')) return
  if (await replaceGoal(row) && editing.value?.id===row.id) reset()
}
</script>

<template>
  <section class="training">
    <p class="personal" v-for="g in reminders(ally,enemy)" :key="g.id">上次复盘 · {{ g.topic }}　{{ g.text }}</p>
    <details>
      <summary>训练记录　{{ pending.length }} 项待练 · {{ goals.length-pending.length }} 项完成</summary>
      <div class="entry">
        <select aria-label="训练英雄" v-model="own" @change="own===vs && (vs='')">
          <option value="">我方英雄</option>
          <option v-for="h in roster" :value="h.id" :key="h.id">{{ h.name }} · {{ h.title }}</option>
        </select>
        <select aria-label="训练对手" v-model="vs">
          <option value="">所有对手</option>
          <option v-for="h in roster" :disabled="own===h.id" :value="h.id" :key="h.id">{{ h.name }} · {{ h.title }}</option>
        </select>
        <select v-model="topic" aria-label="训练主题"><option v-for="t in topics" :key="t">{{ t }}</option></select>
        <textarea v-model="note" maxlength="160" rows="2" aria-label="下局目标" placeholder="下局要改什么？例如，纳尔留 E 躲青钢影二段钩索。"></textarea>
        <button class="btn primary" :disabled="!own || own===vs || !note.trim()" @click="save">{{ editing ? '保存修改' : '记录目标' }}</button>
        <button v-if="editing" @click="reset">取消</button>
        <small>{{username?'保存在当前训练账号中。':'仅在当前浏览器保存，刷新后保留。'}}</small>
      </div>
      <p v-if="frequent">{{ own ? hero(own).name : '全部英雄' }} · 有 {{ frequent[1] }} 项「{{ frequent[0] }}」待练，下局可以先练这一项。</p>
      <section v-if="feedback.recommendations" class="feedback">
        <strong>复盘建议反馈 · {{ feedback.recommendations }} 条</strong>
        <small>只统计从单局复盘加入的建议。反馈覆盖率 = 至少记录过一次后续自评的建议 / 全部复盘建议；执行率 = 自评执行次数 / 已记录自评次数。未记录不等于未执行。</small>
        <div class="feedback-metrics">
          <div>反馈覆盖率 <b>{{ feedback.feedbackCoverage }}%</b><small>{{ feedback.withFeedback }}/{{ feedback.recommendations }} 条有自评</small></div>
          <div>自评执行率 <b>{{ feedback.executionRate==null?'暂无数据':feedback.executionRate+'%' }}</b><small>{{ feedback.executed }}/{{ feedback.attempts }} 次记录为执行</small></div>
          <div>标记完成 <b>{{ feedback.completed }}/{{ feedback.recommendations }}</b><small>手动标记，不代表指标改善</small></div>
        </div>
        <div v-for="item in feedback.topics" :key="item.topic" class="topic-feedback">
          <span>{{ item.topic }}</span>
          <span>{{ item.recommendations }} 条建议 · {{ item.withFeedback }} 条有反馈 · 执行 {{ item.executionRate==null?'暂无':item.executionRate+'%' }}</span>
        </div>
      </section>
      <label><input type="checkbox" v-model="history" /> 包含已完成</label>
      <div class="goal" v-for="g in visible" :key="g.id">
        <small>{{ g.date }} · {{ hero(g.ally).name }} {{ g.enemy ? '对 '+hero(g.enemy).name : '通用' }} · {{ g.topic }}</small>
        <p :class="{done:g.done}">{{ g.text }}</p>
        <Practice :goal="g" />
        <button @click="replaceGoal(g,{...g,done:!g.done})">{{ g.done ? '重新练习' : '标记完成' }}</button>
        <button @click="editing=g; own=g.ally; vs=g.enemy; note=g.text; topic=g.topic">编辑</button>
        <button @click="remove(g)">删除</button>
      </div>
    </details>
    <p v-if="conflict" role="alert">目标已有变更，已读取最新记录。请核对后重试。</p>
    <p v-if="unsaved" role="alert">本地训练记录读写失败，修改可能在刷新后丢失。</p>
  </section>
</template>

<style scoped>
.training{margin:12px 0;font-size:14px}
summary,.goal button{cursor:pointer;color:var(--red)}
.entry{display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin:16px 0}
select{min-width:0;max-width:100%;flex:1 1 155px}
textarea{width:100%;border:1px solid var(--line);padding:10px;font:inherit;resize:vertical}
input{width:auto}
label,small{color:var(--quiet)}
label{display:block;margin:12px 0}
.goal{border-top:1px solid var(--line);padding:10px 0;overflow-wrap:anywhere}
.feedback{margin:14px 0;padding:12px;border:1px solid var(--line);border-radius:8px}
.feedback>strong{display:block}
.feedback-metrics{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin:10px 0}
.feedback-metrics>div{padding:9px;background:var(--paper);font-size:13px}
.feedback-metrics b{display:block;font-size:20px;margin:3px 0}
.topic-feedback{display:flex;justify-content:space-between;gap:12px;padding:6px 0;border-top:1px solid var(--line);font-size:13px}
.topic-feedback span:last-child{color:var(--quiet);text-align:right}
@media(max-width:560px){.feedback-metrics{grid-template-columns:1fr}.topic-feedback{display:block}.topic-feedback span{display:block}.topic-feedback span:last-child{text-align:left}}
.goal button{margin-right:18px}
.done{text-decoration:line-through}
</style>
