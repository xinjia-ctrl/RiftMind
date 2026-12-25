<script setup lang="ts">
import {computed,ref} from 'vue'
import {afterDeath,clock,segments,windows,type Report,type Roster} from './timeline'
const props=defineProps<{report:Report;game:{player:number;roster:Roster};titles:string[]}>()
const emit=defineEmits<{locate:[index:number]}>()
const points=computed(()=>props.report.trend??[])
const curves=computed(()=>segments(points.value))
const spans=computed(()=>windows(points.value,props.report.events))
const down=computed(()=>spans.value.filter(w=>w.delta<0).sort((a,b)=>a.delta-b.delta)[0])
const up=computed(()=>spans.value.filter(w=>w.delta>0).sort((a,b)=>b.delta-a.delta)[0])
const selected=ref<number>()
const active=computed(()=>spans.value.find(w=>w.start.seconds===selected.value)??down.value??up.value??spans.value[0])
const pairs=computed(()=>afterDeath(props.report.events,props.game.player,props.game.roster))
const limit=computed(()=>Math.max(60,points.value.at(-1)?.seconds??0,props.report.events.at(-1)?.seconds??0))
const peak=computed(()=>Math.max(100,...points.value.map(p=>Math.abs(p.goldDiff??0))))
const x=(s:number)=>54+628*s/limit.value
const y=(v:number)=>87-68*v/peak.value
const signed=(v:number)=>v>0?'+'+v:String(v)
function choose(event:MouseEvent) {
  const box=(event.currentTarget as SVGSVGElement).getBoundingClientRect()
  const s=((event.clientX-box.left)*700/box.width-54)*limit.value/628
  const distance=(a:number)=>Math.abs(a+90-s)
  selected.value=spans.value.map(w=>w.start.seconds).sort((a,b)=>distance(a)-distance(b))[0]
}
</script>
<template>
  <section class="trend">
    <div class="head">
      <h3>全局对位经济差</h3>
      <button v-if="down" :aria-pressed="active===down" @click="selected=down.start.seconds">最大回落 {{ down.delta }} 金</button>
      <button v-if="up" :aria-pressed="active===up" @click="selected=up.start.seconds">最大提升 +{{ up.delta }} 金</button>
    </div>
    <template v-if="curves.length">
      <svg viewBox="0 0 700 210" role="img" aria-label="对位经济差折线图，红点代表阵亡，金色菱形代表史诗野怪" @click="choose">
        <rect v-if="active" :x="x(active.start.seconds)" :width="x(active.end.seconds)-x(active.start.seconds)" y="10" height="177" fill="#eae4d5"/>
        <g v-for="v in [peak,0,-peak]" :key="v">
          <line x1="54" x2="682" :y1="y(v)" :y2="y(v)" :stroke="v===0?'#888d89':'#dadbd4'" stroke-dasharray="4 4"/>
          <text x="47" :y="y(v)+4" text-anchor="end">{{ signed(v) }}</text>
        </g>
        <g v-for="line in curves" :key="line[0].seconds">
          <polyline :points="line.map(p=>x(p.seconds)+','+y(p.goldDiff)).join(' ')" fill="none" stroke="#225d56" stroke-width="2.6"/>
          <circle v-for="p in line" :key="p.seconds" :cx="x(p.seconds)" :cy="y(p.goldDiff)" r="3" fill="#225d56">
            <title>{{ clock(p.seconds) }} · {{ signed(p.goldDiff) }} 金</title>
          </circle>
        </g>
        <g v-for="(e,i) in report.events" :key="i" :transform="'translate('+x(e.seconds)+' 176)'">
          <title>{{ titles[i] }}</title>
          <circle v-if="e.kind==='DEATH'" r="4" fill="#b03025"/>
          <path v-else d="M0 -5L5 0L0 5L-5 0Z" fill="#ac761c"/>
        </g>
        <text v-for="i in 5" :key="i" :x="x((i-1)*limit/4)" y="202" :text-anchor="i===5?'end':'middle'">{{ clock(Math.floor((i-1)*limit/4)) }}</text>
      </svg>
      <small>绿线为个人经济减对位经济，断线表示缺少采样。红点为阵亡，金色菱形为史诗野怪。点击图表可切换三分钟区间。</small>
      <template v-if="active">
        <div class="head selection">
          <select aria-label="回看三分钟区间" :value="active.start.seconds" @change="selected=Number(($event.target as HTMLSelectElement).value)">
            <option v-for="w in spans" :key="w.start.seconds" :value="w.start.seconds">{{ clock(w.start.seconds) }}–{{ clock(w.end.seconds) }}</option>
          </select>
          <b>经济差 {{ signed(active.start.goldDiff) }} → {{ signed(active.end.goldDiff) }} 金</b>
          <span>变化 {{ signed(active.delta) }} 金<template v-if="active.cs!=null"> · 补刀差变化 {{ signed(active.cs) }} 刀</template></span>
        </div>
        <button v-for="i in active.indices" :key="i" @click="emit('locate',i)">{{ titles[i] }} ↗</button>
        <small v-if="!active.indices.length">区间内未记录到阵亡或史诗野怪击杀。</small>
      </template>
      <p v-else>缺少连续四个分钟采样，无法比较三分钟变化。</p>
    </template>
    <p v-else>暂无可比较的分钟级对位数据。</p>
    <h3>阵亡后 60 秒内的敌方资源</h3>
    <div v-for="pair in pairs" :key="pair.objective" class="pair">
      <button @click="emit('locate',pair.death)">{{ titles[pair.death] }}</button>
      <span>{{ pair.delay }} 秒后 →</span>
      <button @click="emit('locate',pair.objective)">{{ titles[pair.objective] }} ↗</button>
    </div>
    <small>{{ pairs.length?'每次资源击杀只关联最近一次阵亡。':'未找到符合条件的事件。' }}只表示时间先后，无法据此判断丢失资源的原因。</small>
  </section>
</template>
<style scoped>
.trend{margin:16px 0;padding:14px;background:var(--paper);border:1px solid var(--line);font-variant-numeric:tabular-nums}
.head,.pair{display:flex;align-items:center;flex-wrap:wrap;gap:6px 12px}
h3{font-size:16px;margin:0 auto 0 0}.trend>h3{margin:16px 0 4px;border-top:1px solid var(--line);padding-top:12px}
svg{display:block;width:100%;max-width:900px;cursor:crosshair;margin:auto}
text{font-size:13px;fill:#555e5a}
button,select{font-size:13px;background:white;border:1px solid var(--line);padding:5px 9px;border-radius:4px;margin:3px 0}
button[aria-pressed=true]{color:white;background:#225d56}
.trend>button{margin-right:6px}
small,span{color:var(--quiet);font-size:13px}small{display:block;margin-top:5px}
.selection{margin:10px 0 6px}.pair{gap:4px 8px}
@media(max-width:600px){.trend{padding:9px}text{font-size:19px}}
</style>
