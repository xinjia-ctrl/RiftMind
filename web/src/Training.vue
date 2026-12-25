<script setup lang="ts">
import Practice from './Practice.vue'
import { computed, ref, watch } from 'vue'
import { catalog, hero } from './data'
import { goals, reminders, topics, unsaved } from './training'
const props = defineProps<{ ally?:string; enemy?:string }>()
const own = ref('')
const vs = ref('')
const topic = ref(topics[0])
const note = ref('')
const editing = ref('')
const history = ref(false)
const roster = computed(() => [...catalog.value.heroes].sort((a,b) => a.name.localeCompare(b.name,'zh-CN')))
const pending = computed(() => goals.value.filter(g => !g.done))
const visible = computed(() => history.value ? goals.value : pending.value)
const frequent = computed(() => {
  const counts = new Map<string,number>()
  for (const g of pending.value) {
    if (own.value && own.value !== g.ally) continue
    counts.set(g.topic,(counts.get(g.topic) || 0)+1)
  }
  return [...counts].sort((a,b) => b[1]-a[1]).filter(x => x[1]>=2)[0]
})
function reset() {
  editing.value = note.value = ''
  own.value = props.ally || ''
  vs.value = props.enemy || ''
  topic.value = topics[0]
}
watch(() => [props.ally,props.enemy], () => {
  if (!editing.value && !note.value.trim()) reset()
}, { immediate:true })
function save() {
  if (!own.value || own.value === vs.value || !note.value.trim()) return
  const fields = {ally:own.value,enemy:vs.value,topic:topic.value,text:note.value.trim()}
  const row = goals.value.find(g => g.id === editing.value)
  if (row) {
    const changed = row.ally !== fields.ally || row.enemy !== fields.enemy ||
      row.topic !== fields.topic || row.text !== fields.text
    if (changed && row.attempts.length) {
      if (!confirm('修改目标会清空这项目标的自评，继续吗？')) return
      row.attempts = []
    }
    Object.assign(row,fields)
  }
  else goals.value.unshift({...fields,id:crypto.randomUUID(),date:new Date().toLocaleDateString('zh-CN'),done:false,attempts:[]})
  reset()
}
function remove(id:string) {
  if (!confirm('删除这条训练记录及其自评？')) return
  goals.value = goals.value.filter(g => g.id!==id)
  if (editing.value === id) reset()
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
        <small>仅在当前浏览器保存，刷新后保留。</small>
      </div>
      <p v-if="frequent">{{ own ? hero(own).name : '全部英雄' }} · 有 {{ frequent[1] }} 项「{{ frequent[0] }}」待练，下局可以先练这一项。</p>
      <label><input type="checkbox" v-model="history" /> 包含已完成</label>
      <div class="goal" v-for="g in visible" :key="g.id">
        <small>{{ g.date }} · {{ hero(g.ally).name }} {{ g.enemy ? '对 '+hero(g.enemy).name : '通用' }} · {{ g.topic }}</small>
        <p :class="{done:g.done}">{{ g.text }}</p>
        <Practice :goal="g" />
        <button @click="g.done=!g.done">{{ g.done ? '重新练习' : '标记完成' }}</button>
        <button @click="editing=g.id; own=g.ally; vs=g.enemy; note=g.text; topic=g.topic">编辑</button>
        <button @click="remove(g.id)">删除</button>
      </div>
    </details>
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
.goal button{margin-right:18px}
.done{text-decoration:line-through}
</style>
