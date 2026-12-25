<script setup lang="ts">
import {computed,ref,onUnmounted} from 'vue'
import {weekly,positions} from './plan'
import type {Sample} from './timeline'
import {hero} from './data'
const props=defineProps<{rows:Sample[];filter:string}>()
const now=ref(Date.now())
const timer=setInterval(()=>{now.value=Date.now()},60000)
onUnmounted(()=>clearInterval(timer))
const report=computed(()=>weekly(props.rows,props.filter,now.value))
const signed=(n:number)=>(n>0?'+':'')+n
</script>

<template>
  <section>
    <strong>训练周报 · 近 7 天</strong>
    <small>按开局时间与此前 7 天比较，仅统计画像中有位置和 10 分钟采样的对局。每项两期各需至少 3 场有效记录才显示变化。</small>
    <p v-if="!report.length">近 7 天还没有符合条件的记录。可以手动加入单局复盘，或在页面同步前勾选自动加入。</p>
    <article v-for="g in report" :key="g.champion+'/'+g.role">
      <b>{{ hero(g.champion)?.name || g.champion }} · {{ positions[g.role] }}</b>
      <div class="metrics">
        <div>10 分钟前零阵亡
          <strong>{{ g.recent.safe }}/{{ g.recent.games.length }} 场 · {{ g.recent.rate }}%</strong>
          <small>此前 {{ g.prior.safe }}/{{ g.prior.games.length }} 场 · {{ g.safeDelta==null?'样本不足':signed(g.safeDelta)+' 个百分点' }}</small>
        </div>
        <div>10 分钟平均对位经济差
          <strong>{{ g.recent.gold==null?'暂无对位数据':signed(g.recent.gold)+' 金' }} · {{ g.recent.compared }} 场</strong>
          <small>此前 {{ g.prior.gold==null?'无数据':signed(g.prior.gold)+' 金' }}（{{ g.prior.compared }} 场）· {{ g.goldDelta==null?'样本不足':signed(g.goldDelta)+' 金' }}</small>
        </div>
      </div>
      <p v-if="g.focus">根据近 7 天最后三场，下一轮建议{{ g.focus.metric==='gold'?'缩小 10 分钟经济落后':g.focus.baseline===3?'保持前 10 分钟零阵亡':'优先减少前 10 分钟阵亡' }}。</p>
      <p v-else>近 7 天再积累 {{ 3-g.recent.games.length }} 场同英雄同位置对局，就能给出训练方向。</p>
      <details>
        <summary>核对两期对局</summary>
        <div v-for="period in [g.recent,g.prior]" :key="period===g.recent?'recent':'prior'">
          <small v-for="r in period.games" :key="r.id">{{ period===g.recent?'近 7 天':'此前 7 天' }} · {{ new Date(r.started).toLocaleString('zh-CN') }} · {{ r.id }} · {{ r.early?'前期有阵亡':'前期零阵亡' }} · {{ r.gap==null?'无对位数据':signed(r.gap)+' 金' }}</small>
        </div>
      </details>
    </article>
  </section>
</template>
<style scoped>
section,article{border-top:1px solid var(--line);margin-top:14px;padding-top:12px}
small{display:block;color:var(--quiet);margin-top:4px}
.metrics{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,240px),1fr));gap:12px;margin:10px 0;font-size:14px}
.metrics div{padding:12px;background:var(--paper)}
.metrics strong{display:block;font-size:18px;margin-top:4px}
summary{cursor:pointer;color:var(--red);font-size:14px;margin-top:6px}
</style>
