<script setup lang="ts">
import {username} from './account.ts'
import {computed,ref,watch} from 'vue'
import {hero} from './data'
import {groups,positions} from './plan'
import {pool,ranks} from './pool'
import {goals} from './training'
import {trend} from './memory'
import {personal} from './personal'
import type {Sample} from './timeline'
import CloudAdvice from './CloudAdvice.vue'

const props=defineProps<{rows:Sample[];filter:string}>()
const options=computed(()=>groups(props.rows,props.filter).filter(g=>hero(g.champion)))
const key=(g:{champion:string;role:string})=>g.champion+'/'+g.role
const selected=ref('')
const group=computed(()=>options.value.find(g=>key(g)===selected.value) ?? options.value[0])
const change=computed(()=>group.value && trend(group.value.games))
const money=(v:number|null)=>v==null?'—':(v>0?'+':'')+v+' 金'
const includeLocal=ref(false)
watch(()=>group.value && key(group.value),()=>{includeLocal.value=false})
const summary=computed(()=>group.value && personal(group.value,includeLocal.value?pool.members:null,
  includeLocal.value?goals.value:null))
</script>
<template>
  <section class="personal">
    <strong>个性化教练</strong>
    <template v-if="summary">
      <select aria-label="个性化分析英雄与位置" :value="key(group)" @change="selected=($event.target as HTMLSelectElement).value">
        <option v-for="g in options" :key="key(g)" :value="key(g)">{{ hero(g.champion).name }} · {{ positions[g.role] }}</option>
      </select>
      <p>画像中最近 {{ summary.games }} 场 · 当前模式范围</p>
      <div class="metrics">
        <div>10 分钟前有阵亡<b>{{ summary.early }} / {{ summary.games }} 场</b></div>
        <div>10 分钟平均对位经济差<b>{{ summary.gap==null?'缺少数据':(summary.gap>0?'+':'')+summary.gap+' 金 · '+summary.compared+' 场' }}</b></div>
      </div>
      <small v-if="summary.games<3">不足三场，建议先验证一个动作，暂不判断长期表现。</small>
      <details class="history" open>
        <summary>长期表现 · 仅本机 · {{ group.games.length }} 场</summary>
        <p v-if="change.prior">前 10 分钟零阵亡场次　此前 {{ 3-change.prior.early }}/3 → 最近 {{ 3-change.recent.early }}/3</p>
        <p v-if="change.delta!=null">10 分钟平均经济差　{{ money(change.prior?.gap ?? null) }} → {{ money(change.recent.gap) }}（变化 {{ money(change.delta) }}）</p>
        <small v-else-if="change.prior">部分场次缺少经济差，暂不比较经济变化。</small>
        <small v-else>再记住 {{ 6-group.games.length }} 场同英雄、同位置的有效对局，即可对比连续两组三场。</small>
        <details>
          <summary>查看已记住的对局</summary>
          <div class="sample" v-for="g in group.games" :key="g.id">
            <time>{{ new Date(g.started).toLocaleString('zh-CN') }}</time>
            <span>{{ g.early?'前 10 分钟有阵亡':'前 10 分钟零阵亡' }}</span>
            <span>10 分钟经济差 {{ money(g.gap) }}</span>
          </div>
        </details>
      </details>
      <label><input v-model="includeLocal" type="checkbox"> 附上这个英雄的英雄池定位和练习统计（{{username?'当前训练账号':'本浏览器各账号共用'}}）</label>
      <p v-if="includeLocal">{{ summary.rank==null?'未加入英雄池':ranks[summary.rank] }} ·
        {{ summary.topic ? summary.topic+'练习最近 '+summary.attempts+' 次达标 '+summary.hits+' 次':'暂无练习打卡' }}</p>
      <small>发送范围为英雄、位置、最近 {{ summary.games }} 场汇总、勾选的练习信息及打法和团战攻略。不会附带账号、对局编号、备注或训练原文。</small>
      <CloudAdvice :personal="summary" :ids="[summary.champion+'/打法',summary.champion+'/团战']" />
    </template>
    <p v-else>请加入有明确位置和 10 分钟数据的对局。</p>
  </section>
</template>
<style scoped>
.history{padding:10px 12px;border:1px solid var(--line);margin-top:12px}.history details{margin-top:10px;font-size:13px}.sample{display:flex;flex-wrap:wrap;justify-content:space-between;gap:8px;padding:8px 0;border-top:1px solid var(--line)}summary{cursor:pointer}
.personal{border-top:1px solid var(--line);margin-top:14px;padding-top:14px}
select{margin-left:12px;max-width:95%}
.metrics{display:flex;flex-wrap:wrap;gap:8px;margin:10px 0}
.metrics div{flex:1 1 170px;background:var(--paper);padding:10px 14px;font-size:13px}
.metrics b{display:block;font-size:18px;margin-top:5px}
label,small{display:block;color:var(--quiet);margin-top:10px;font-size:13px}
label{cursor:pointer;color:var(--ink)}
</style>
