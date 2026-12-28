<script setup lang="ts">
import {computed} from 'vue'
import {clock,deathReview,type Report,type ReviewGame} from './timeline'
import {addGoal,goals,unsaved} from './training'
import {hero} from './data'

const props=defineProps<{
  game:Pick<ReviewGame,'player'|'roster'|'role'|'deaths'|'champion'>
  report:Report;selected:number;names:(id:number)=>string;labels:Record<string,string>
}>()
const emit=defineEmits<{locate:[index:number]}>()
const review=computed(()=>deathReview(props.report,props.game))
const active=computed(()=>review.value.deaths.find(d=>d.index===props.selected))
const signed=(v:number)=>(v>0?'+':'')+v
const saved=computed(()=>goals.value.some(g=>!g.done && g.source==='review' && g.role===props.game.role && g.ally===props.game.champion && g.text===active.value?.advice))
function train() {
  const d=active.value
  if (!d || saved.value || !review.value.complete || !hero(props.game.champion)) return
  return addGoal({id:crypto.randomUUID(),ally:props.game.champion,enemy:'',
    source:'review',role:props.game.role,metric:d.objectives.length?'ready':d.early?'safe':undefined,
    topic:d.objectives.length?'团战':d.early?'防抓':'其他',text:d.advice,
    date:new Date().toLocaleDateString('zh-CN'),done:false,attempts:[]})
}
</script>

<template>
  <section v-if="review.deaths.length" class="death">
    <h3>阵亡分析 · {{ review.deaths.length }} 次</h3>
    <p v-if="review.complete">前 10 分钟 {{ review.deaths.filter(d=>d.early).length }} 次　多人参与 {{ review.deaths.filter(d=>d.enemies.length>=2).length }} 次。全场有 {{ review.deaths.filter(d=>d.objectives.length).length }} 次阵亡后 60 秒内敌方拿到资源</p>
    <p v-else>阵亡记录与结算不一致，以下只展示已记录事件，暂不关联资源或生成训练目标。</p>
    <div class="switch">
      <button v-for="d in review.deaths" :key="d.index" :aria-pressed="selected===d.index" @click="emit('locate',d.index)">
        {{ clock(d.time) }} <b v-if="review.complete && d===review.priority">优先回看</b>
      </button>
    </div>
    <template v-if="active">
      <b>回看 {{ clock(active.start) }} – {{ clock(active.time) }}</b>
      <p>敌方参与 · {{ active.enemies.length ? active.enemies.length+' 人（'+active.enemies.map(names).join('、')+'）' : '未确认' }}</p>
      <p v-if="active.before?.goldDiff!=null">
        {{ clock(active.before.seconds) }} 对位经济差 {{ signed(active.before.goldDiff) }} 金
        <template v-if="active.delta!=null && active.after?.goldDiff!=null">
          → {{ clock(active.after.seconds) }} 为 {{ signed(active.after.goldDiff) }} 金（变化 {{ signed(active.delta) }} 金）
        </template>
      </p>
      <p v-else>此前 60 秒内没有可用的对位经济差采样。</p>
      <button class="objective" v-for="link in active.objectives" :key="link.objective" @click="emit('locate',link.objective)">
        {{ link.delay }} 秒后敌方拿下{{ labels[report.events[link.objective].kind] }} · 定位事件 →
      </button>
      <p v-if="review.complete">{{ active.advice }}</p>
      <button class="objective" v-if="review.complete && hero(game.champion)" :disabled="saved" @click="train">{{ saved?'已在待练列表':'加入通用待练目标 ＋' }}</button>
      <small v-if="unsaved">本机训练记录未能保存。</small>
    </template>
    <p v-else>选择上方阵亡时间，查看当时的对位经济与参与英雄。</p>
    <small>优先回看随后敌方拿到资源的阵亡，其次是前期多人参与的阵亡，再看首次阵亡。经济变化包含同期发育和其他事件，不能全部归因于阵亡。</small>
  </section>
</template>
<style scoped>
.death{background:var(--paper);margin-top:14px;padding:14px 16px;border-left:3px solid var(--red);font-size:14px}
h3{font-size:16px}
.switch{display:flex;gap:8px;flex-wrap:wrap;margin:12px 0}
.switch button{padding:4px 10px;border:1px solid var(--line);border-radius:4px;background:white}
.switch button[aria-pressed=true]{background:var(--ink);color:white}
p{margin:6px 0}
.objective{display:block;color:var(--red);margin:6px 0}
small,button:disabled{display:block;color:var(--quiet)}
</style>
