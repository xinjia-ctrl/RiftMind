<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {catalog,hero,source} from './data'
import {clock,type Report} from './timeline'
import {focusFor,signed,type Game} from './focus'
import {positions} from './plan'

const props=defineProps<{game:Game;report?:Report;loading?:boolean;error?:string;demo?:boolean}>()
const emit=defineEmits<{locate:[index?:number];retry:[]}>()
const focus=computed(()=>props.report && focusFor(props.game,props.report))
const guide=computed(()=>catalog.value.matches.find(m=>m.ally===props.game.champion && m.enemy===props.game.opponent))
const measure=ref<'gold'|'cs'>('gold')
watch(()=>props.report,()=>{measure.value=focus.value?.metric==='cs'?'cs':'gold'},{immediate:true})
const points=computed(()=>{
  const r=props.report
  const list=r?.trend?.length?r.trend:r?.points??[]
  return list.filter(p=>p.seconds<660).map(p=>({s:p.seconds,value:measure.value==='gold'?p.goldDiff:p.csDiff}))
})
const axis=computed(()=>Math.max(measure.value==='gold'?100:5,...points.value.map(p=>Math.abs(p.value??0))))
const limit=computed(()=>Math.max(600,points.value.at(-1)?.s??0))
const x=(s:number)=>56+476*s/limit.value
const y=(n:number)=>91-66*n/axis.value
const marker=computed(()=>focus.value?.event!=null && focus.value.end!=null && focus.value.end<=limit.value?focus.value.end:undefined)
const lines=computed(()=>{
  const groups:{s:number;v:number}[][]=[]
  for(const p of points.value){
    if(p.value==null)continue
    const prior=groups.at(-1)?.at(-1)
    if(!prior||Math.floor(p.s/60)!==Math.floor(prior.s/60)+1)groups.push([])
    groups.at(-1)!.push({s:p.s,v:p.value})
  }
  return groups
})
const mm=(seconds:number)=>clock(seconds).padStart(5,'0')
</script>

<template>
  <div class="focus">
    <section class="evidence">
      <div class="line">
        <b class="badge">{{demo?'模拟对局':'本场复盘'}} · {{positions[game.role]||'位置未知'}}</b>
        <span>{{game.kills}} / {{game.deaths}} / {{game.assists}}　·　{{clock(game.seconds)}}</span>
      </div>
      <h2>{{hero(game.champion)?.name||game.champion}} <i>vs</i> {{hero(game.opponent)?.name||game.opponent||'对位未知'}}</h2>
      <p v-if="loading" role="status">正在读取这场比赛的时间线…</p>
      <template v-else-if="focus">
        <h3>{{focus.title}}</h3>
        <p>{{focus.fact}}</p>
        <div class="plot" v-if="points.length">
          <div class="line">
            <b>前 10 分钟对位差</b>
            <div class="switch">
              <button :aria-pressed="measure==='gold'" @click="measure='gold'">经济差</button>
              <button :aria-pressed="measure==='cs'" @click="measure='cs'">补刀差</button>
            </div>
          </div>
          <svg v-if="lines.length" viewBox="0 0 558 196" role="img"
            :aria-label="measure==='gold'?'前十分钟对位经济差，单位金':'前十分钟对位补刀差，单位刀'">
            <g v-for="n in [axis,0,-axis]" :key="n">
              <line x1="56" x2="532" :y1="y(n)" :y2="y(n)" :stroke="n?'#e0e6e5':'#a9b9bc'" stroke-dasharray="4 3"/>
              <text x="47" :y="y(n)+5" text-anchor="end">{{signed(n)}}</text>
            </g>
            <g v-for="line in lines" :key="line[0].s">
              <polyline :points="line.map(p=>x(p.s)+','+y(p.v)).join(' ')" stroke="#146b61" stroke-width="3" fill="none" stroke-linejoin="round"/>
              <circle v-for="p in line" :key="p.s" :cx="x(p.s)" :cy="y(p.v)" r="4.5" fill="#146b61" stroke="white" stroke-width="1.5">
                <title>{{mm(p.s)}} · {{signed(p.v)}} {{measure==='gold'?'金':'刀'}}</title>
              </circle>
            </g>
            <g v-if="marker!=null">
              <line :x1="x(marker)" :x2="x(marker)" y1="21" y2="162" stroke="#b74431" stroke-dasharray="4 3"/>
              <text class="mark" :x="Math.min(502,Math.max(68,x(marker)))" y="15" text-anchor="middle">{{mm(marker)}} 阵亡</text>
            </g>
            <text v-for="n in [0,2,4,6,8,10]" :key="n" :x="x(n*60)" y="187" text-anchor="middle">{{mm(n*60)}}</text>
          </svg>
          <p v-else>缺少有效对位采样，无法计算这项差值。</p>
          <small>本人减去同位置对手。缺失采样不连线，时间先后不能证明因果。</small>
          <details>
            <summary>核对{{measure==='gold'?'经济差':'补刀差'}}采样</summary>
            <div class="values"><span v-for="p in points" :key="p.s">{{mm(p.s)}}　{{p.value==null?'—':signed(p.value)+(measure==='gold'?' 金':' 刀')}}</span></div>
          </details>
        </div>
        <button v-if="!demo" class="link" @click="emit('locate',focus.event)">查看完整时间线 →</button>
      </template>
      <template v-else>
        <h3>这场暂时只有结算数据</h3>
        <p role="alert">{{error||'尚未读到时间线。'}}</p>
        <small>没有足够证据定位失误，本场暂不计入训练。</small>
        <button class="link" @click="emit('retry')">{{demo?'模拟重新读取时间线':'重新读取时间线'}} →</button>
      </template>
    </section>
    <section class="advice">
      <b class="badge">{{focus?.action?'下局只练一件事':'复盘提示'}}</b>
      <template v-if="focus">
        <h3 v-if="focus.action">{{focus.action}}</h3>
        <div class="prompt">
          <b>{{focus.start!=null && focus.end!=null?'回看 '+mm(focus.start)+' – '+mm(focus.end):'回看问题'}}</b>
          <p>{{focus.question}}</p>
        </div>
      </template>
      <p v-else-if="loading">稍等片刻，建议会和核对过的事件一起出现。</p>
      <p v-else>{{guide?'可先看对线备忘。':''}}读到时间线后再分析本场表现。</p>
      <details v-if="guide" class="guide">
        <summary>对线备忘 · {{guide.title}}</summary>
        <p>{{guide.steps[1]}}</p><small>来自{{source==='MySQL'?'本机攻略库':'内置攻略'}} · 三级后，供同一对位参考。</small>
      </details>
      <slot/>
    </section>
  </div>
</template>
<style scoped>
.focus{display:grid;grid-template-columns:minmax(0,1.45fr) minmax(0,1fr);gap:18px;align-items:start;margin:18px 0 26px;color:#182e3c}
section{border:1px solid var(--line);background:white;border-radius:14px;padding:clamp(18px,2.3vw,32px);min-width:0}
.advice{background:#fafcf9;border-top:3px solid var(--teal)}
.line,.switch{display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;font-size:14px}
.badge,.line span{font-size:13px;color:var(--teal);letter-spacing:.025em}
.evidence .badge,.mark{color:var(--red);fill:var(--red)}
.line span,small{color:var(--quiet);font-variant-numeric:tabular-nums}
h2{font-size:clamp(24px,2.3vw,32px);margin:7px 0 18px;line-height:1.35}h2 i{font:italic 700 16px var(--display);color:#798a93;margin:0 4px}
h3{font-size:19px;line-height:1.6;margin:8px 0}.advice h3{font-size:clamp(18px,1.6vw,22px)}
p{line-height:1.7;color:#495d67;margin:5px 0;font-size:15px}small{display:block;font-size:13px}
.prompt{background:#eaf2ef;padding:14px 16px;margin:16px 0;border-radius:8px}.prompt b{font-size:13px;color:var(--teal)}
.prompt p{margin-bottom:0;font-size:14px}.plot,.guide{border-top:1px solid var(--line);margin-top:18px;padding-top:16px}
.switch{padding:3px;background:#eff3f3;border-radius:7px;gap:3px}.switch button{font-size:13px;padding:4px 10px;border-radius:5px}
.switch button[aria-pressed=true]{background:white;font-weight:600;box-shadow:0 1px 4px #13283b1a}
svg{width:100%;display:block;margin:10px 0;font:14px var(--display);fill:#556973}
summary,.link{font-size:14px;font-weight:600;cursor:pointer;color:var(--teal)}.link,details{margin-top:12px}.link:hover,summary:hover{color:var(--red)}
.values{display:grid;grid-template-columns:repeat(auto-fit,minmax(120px,1fr));font-size:13px;margin-top:8px;gap:5px}
@media(max-width:780px){.focus{grid-template-columns:1fr;gap:12px}.switch button{padding:5px 7px}svg{font-size:17px}}
</style>
