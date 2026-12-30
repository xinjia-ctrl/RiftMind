<script setup lang="ts">
import {personal,username} from './account'
import {choices,preference,type Preference} from './recall'
import {computed,ref,watch,onScopeDispose} from 'vue'
import {summarize} from './timeline'
import {useProfile} from './profileStore'
import Weekly from './Weekly.vue'
import PersonalCoach from './PersonalCoach.vue'
import Plan from './Plan.vue'
import {metricNames,positions} from './plan'
import {goals} from './training'
import {hero,standalone} from './data'
const props=defineProps<{account:string;queue:number}>()
const key=computed(()=>'rm.profile.v1.'+props.account.trim().toLowerCase())
const preferenceKey='rm.recall.v1.'+props.account.trim().toLowerCase()
const choice=ref<Preference>('off')
const issue=ref(false)
function readChoice(){
  try {
    choice.value=preference(personal().getItem(preferenceKey))
    issue.value=false
  } catch { choice.value='off';issue.value=true }
}
function changeChoice(event:Event){
  const select=event.target as HTMLSelectElement
  const next=preference(select.value)
  try {
    if(next==='auto')personal().removeItem(preferenceKey)
    else personal().setItem(preferenceKey,next)
    choice.value=next
    issue.value=false
  } catch { select.value=choice.value;issue.value=true }
}
readChoice()
function syncChoice(event:StorageEvent){
  if(!username && (event.key===null || event.key===preferenceKey))readChoice()
}
window.addEventListener?.('storage',syncChoice)
onScopeDispose(()=>window.removeEventListener?.('storage',syncChoice))
const plan=ref<InstanceType<typeof Plan>>()
const {auto,backup,backupStatus,backingUp,state,error,add,start,end,rate,ratingIssue,updateActions,dismiss,clear:clearProfile,refresh}=useProfile(props.account.trim().toLowerCase())
const {enabled,busy:syncing,status:syncStatus}=auto
const rows=computed(()=>state.value.rows)
const filter=ref('')
const scoped=computed(()=>rows.value.filter(r=>!props.queue || r.queue===props.queue))
const reminders=computed(()=>scoped.value.filter(r=>r.reminder && (!filter.value || r.champion===filter.value)))
const stats=computed(()=>summarize(scoped.value.filter(r=>!filter.value || r.champion===filter.value)))
watch(rows,next=>{
  if(!next.some(r=>r.champion===filter.value))filter.value=''
})
function clear(){
  if(confirm('清除本账号的复盘画像、三场计划和训练历史？训练偏好和手动训练目标会保留。'))void clearProfile()
}
function showMatch(champion:string,role:string){
  if(!scoped.value.some(g=>g.champion===champion))return
  filter.value=champion
  plan.value?.selectRole(champion,role)
}
defineExpose({choice,add,rate,ratingIssue,rows,history:computed(()=>state.value.history),error,showMatch,active:computed(()=>state.value.plan)})
</script>
<template>
  <details class="preferences">
    <summary>长期记忆 · {{choices[choice]}}</summary>
    <label>复盘练习偏好
      <select :value="choice" @change="changeChoice">
        <option v-for="(name,id) in choices" :key="id" :value="id">{{name}}</option>
      </select>
    </label>
    <p>偏好按 Riot ID {{username?'随登录账号保存':'保存在当前浏览器'}}，选择「根据近期表现」可删除手动偏好。偏好不发送给模型。</p>
    <small>关闭后，单局深度复盘和多场教练不再召回历史对局摘要。画像统计、训练计划、已保存的问答仍保留。</small>
    <p v-if="issue" role="alert">偏好读写失败，请检查存储权限后重试。</p>
  </details>
  <aside v-if="rows.length || state.plan || state.history.length || error">
    <strong>我的复盘画像</strong>
    <select v-model="filter" aria-label="按英雄查看画像">
      <option value="">全部英雄</option>
      <option v-for="id in new Set(scoped.map(r=>r.champion))" :key="id" :value="id">{{ hero(id)?.name || id }}</option>
    </select>
    <button @click="clear">清除本账号画像</button>
    <p v-if="error" role="alert">本地记录读写失败，暂时无法加入画像。<button @click="refresh">重新读取</button></p>
    <p v-else>已选 {{ stats.count }} 场中，{{ stats.early }} 场在 10 分钟前阵亡，{{ stats.multi }} 场有多人参与击杀你。
      <template v-if="stats.gap!=null">10 分钟平均经济差 {{ stats.gap>0?'+':'' }}{{ stats.gap }} 金（{{ stats.compared }} 场有对位数据）。</template>
    </p>
    <small>本机按账号保留最近 50 场保存的对局，当前统计{{ queue===420?'单双排':queue===440?'灵活排位':'所有模式' }}。多人参与指击杀者和助攻者合计至少两名敌方英雄。</small>
    <div v-if="reminders.length && !error" class="reminders">
      <details :open="reminders.length<=3">
        <summary>下局提醒 · {{reminders.length}}</summary>
        <div v-for="r in reminders" :key="r.id">
          <b>{{hero(r.champion)?.name||r.champion}} · {{positions[r.role]||'位置未知'}}</b>
          <small>　{{new Date(r.started).toLocaleDateString('zh-CN')}}</small>
          <button @click="dismiss(r.id)">移除提醒</button>
          <p>{{r.reminder}}</p>
          <small v-if="r.reminderMetric">核对指标 · {{metricNames[r.reminderMetric]}}</small>
        </div>
      </details>
    </div>
    <p v-if="ratingIssue && state.plan" role="alert">逐局自评未保存，请核对最新进度后重试。</p>
    <Plan v-if="!error" ref="plan" :queue="queue" :rows="scoped" :filter="filter" :plan="state.plan" :history="state.history" :goals="goals" @start="start" @end="end" @rate="rate" @check="updateActions" />
    <details v-if="!error">
      <summary>训练周报与长期表现</summary>
      <Weekly :rows="scoped" :filter="filter" />
      <PersonalCoach :key="key" :rows="scoped" :filter="filter" />
    </details>
  </aside>
  <aside v-else>
    <strong>复盘记忆 · 仅本机</strong>
    <p>在赛后复盘中保存一条下局提醒，或批量加入最近的峡谷对局。积累三场同英雄、同位置的有效记录后，就能开始训练。</p>
    <small>请选有 10 分钟采样、位置明确且阵亡记录完整的对局。加入画像只保存在本机，点击云端分析才会发送摘要。</small>
  </aside>
  <details v-if="!standalone">
    <summary>本机服务备份与恢复 · {{enabled?'自动保存已开启':'手动模式'}} {{syncStatus}}</summary>
    <p>仅限 127.0.0.1 本机服务。按账号备份全部模式的画像、当前计划和历史，不含独立待练清单。清除浏览器数据不会删除备份。</p>
    <button v-if="enabled" :disabled="syncing" @click="auto.stop()">关闭自动保存</button>
    <button v-else :disabled="backingUp || syncing || error" @click="backupStatus='';auto.enable()">开启自动保存</button>
    <small v-if="enabled">本账号修改会自动写入本机服务。先关闭自动保存，再手动恢复或删除。</small>
    <template v-else>
    <button :disabled="backingUp || syncing || error" @click="backup('save')">备份画像</button>
    <button :disabled="backingUp || syncing || error" @click="backup('restore')">恢复到空画像</button>
    <button :disabled="backingUp || syncing" @click="backup('delete')">删除服务备份</button>
    </template>
    <p role="status">{{backingUp?'正在访问本机服务…':backupStatus}}</p>
  </details>
</template>
<style scoped>
summary{cursor:pointer;color:var(--red);margin-top:16px}
aside{border:1px solid var(--line);padding:20px;background:#fffc;border-radius:12px;margin:16px 0}
aside>p{margin:8px 0}
.reminders{margin:16px 0;padding:14px 18px;color:var(--teal);background:#e8f1ed;border-radius:8px}
.reminders summary{margin:0;font-weight:600;color:var(--teal)}.reminders div{margin:8px 0;font-size:14px}.reminders p{color:var(--ink)}
select,button{font-size:13px;margin-left:12px}
small,button{color:var(--quiet)}
</style>
