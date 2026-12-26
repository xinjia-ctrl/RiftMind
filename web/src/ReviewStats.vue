<script setup lang="ts">
import {computed,onUnmounted,ref} from 'vue'
import {estimateCost} from './reviewCost'
type Step={name:string;ms:number;ok:boolean;model:boolean;input:number;output:number}
type Trace={id:string;started:number;mode:string;outcome:string;ms:number;fallbacks:number;steps:Step[]}
type Batch={requests:number;completed:number;p95:number;fallbacks:number}
type Check={group:string;name:string;passed:boolean}
type Stats={storage:string;latest:Batch;prior:Batch;evaluations:{time:number;checks:Check[]}[];requests:number;completed:number;interrupted:number;fallbacks:number;p95:number;tools:number;
  models:number;missing:number;input:number;output:number;recent:Trace[];checks:Check[]}
const stats=ref<Stats>()
const failed=ref(false)
const loading=ref(false)
const inputRate=ref<number|string>('')
const outputRate=ref<number|string>('')
const cost=computed(()=>estimateCost(stats.value,inputRate.value,outputRate.value))
const passed=computed(()=>stats.value?.checks.filter(c=>c.passed).length??0)
let pending:AbortController|undefined
async function refresh(evaluate=false){
  pending?.abort()
  const controller=new AbortController()
  pending=controller
  loading.value=true
  failed.value=false
  try{
    const response=await fetch('/api/v1/coach/agent/'+(evaluate?'evaluate':'metrics'),{
      signal:controller.signal,...(evaluate?{method:'POST',headers:{'X-RiftMind-Evaluate':'1'}}:{})})
    if(!response.ok) throw Error()
    const data=await response.json()
    if(!Array.isArray(data.evaluations)||!data.latest||!data.prior||!Array.isArray(data.checks)||!Array.isArray(data.recent)) throw Error()
    if(pending===controller) stats.value=data
  }catch{
    if(!controller.signal.aborted) failed.value=true
  }finally{
    if(pending===controller) loading.value=false
  }
}
function toggle(event:Event){
  if((event.target as HTMLDetailsElement).open) void refresh()
  else pending?.abort()
}
onUnmounted(()=>pending?.abort())
</script>
<template>
  <details class="monitor" @toggle="toggle">
    <summary>复盘 Agent · 运行与评测</summary>
    <div class="bar">
      <span>本机所有账号 · 最近 100 次智能复盘</span>
      <span v-if="stats" :class="{bad:stats.storage==='unavailable'}">{{stats.storage==='sqlite'?'已启用本机 SQLite':stats.storage==='unavailable'?'数据库不可用，新增记录仅保留至重启':'内存模式 · 重启清空'}}</span>
      <button type="button" :disabled="loading" @click="refresh(true)">{{ loading?'读取中…':'重测并保存' }}</button>
    </div>
    <p v-if="failed" role="alert">无法读取统计，请确认已启动 v5.7 或更高版本的后端。</p>
    <template v-else-if="stats">
      <div class="tiles">
        <div>完成 / 请求<b>{{ stats.completed }} / {{ stats.requests }}</b>失败 {{ stats.requests-stats.completed-stats.interrupted }} · 中断 {{ stats.interrupted }}</div>
        <div>完成耗时 P95<b>{{ stats.completed?stats.p95+' ms':'—' }}</b>工具 {{ stats.tools }} 次 · 回退 {{ stats.fallbacks }} 次</div>
        <div>已知 Token<b>{{ (stats.input+stats.output).toLocaleString() }}</b>输入 {{ stats.input }} · 输出 {{ stats.output }}</div>
        <div>已知用量估算<b>{{ cost }}</b>模型步骤 {{ stats.models }} 次 · 缺用量 {{ stats.missing }} 次</div>
      </div>
      <div class="bar">
        <label>输入单价 <input v-model.number="inputRate" type="number" min="0" step="any" placeholder="待填"></label>
        <label>输出单价 <input v-model.number="outputRate" type="number" min="0" step="any" placeholder="待填"></label>
        <span>元 / 百万 Token · 统一单价估算，未区分缓存折扣，仅统计有用量的步骤</span>
      </div>
      <details class="row" v-if="stats.requests" open>
        <summary>最近两组复盘表现</summary>
        <table>
          <thead><tr><th>按执行顺序</th><th>完成 / 请求</th><th>完成耗时 P95</th><th>回退次数</th></tr></thead>
          <tbody>
            <tr v-for="(b,index) in [stats.latest,stats.prior]" :key="index">
              <th>{{index?'此前':'最近'}} 20 次</th>
              <td>{{b.completed}} / {{b.requests}}</td>
              <td>{{b.completed?b.p95+' ms':'—'}}</td>
              <td>{{b.requests?b.fallbacks:'—'}}</td>
            </tr>
          </tbody>
        </table>
        <small v-if="stats.prior.requests<20">样本不足 40 次，按实际记录展示，两组不重叠。</small>
      </details>
      <details class="row" open>
        <summary>离线回归测试 · {{stats.evaluations.length?'最近保存':'当前预览'}} · {{ passed }} / {{ stats.checks.length }} 通过</summary>
        <progress :value="passed" :max="stats.checks.length" aria-label="离线测试通过数"></progress>
        <div class="checks">
          <span v-for="c in stats.checks" :key="c.name" :class="{bad:!c.passed}">
            {{ c.passed?'✓':'未通过' }} {{ c.group }} · {{ c.name }}
          </span>
        </div>
        <small>使用固定样例验证本地规则，不请求模型，不衡量生成回答质量。</small>
      </details>
      <details v-if="stats.evaluations.length" class="row">
        <summary>评测历史 · 最近 {{stats.evaluations.length}} 次</summary>
        <div v-for="(e,i) in stats.evaluations" :key="i">
          {{new Date(e.time).toLocaleString()}} · {{e.checks.filter(c=>c.passed).length}} / {{e.checks.length}} 通过
          <span v-for="c in e.checks.filter(c=>!c.passed)" :key="c.name" class="bad"> · {{c.name}}</span>
        </div>
      </details>
      <strong>最近 10 条执行记录</strong>
      <p v-if="!stats.recent.length">尚无记录。完成一次智能复盘后刷新查看，单局追问和 MCP 查询不计入。</p>
      <details class="row" v-for="t in stats.recent" :key="t.id">
        <summary>{{ new Date(t.started).toLocaleString() }} · {{ t.mode }} · {{ t.outcome }} · {{ t.ms }} ms · 回退 {{ t.fallbacks }} 次</summary>
        <small>Trace ID {{ t.id }}</small>
        <p v-if="!t.steps.length">未进入模型或工具步骤。</p>
        <div v-for="(s,i) in t.steps" :key="i" class="step" :class="{bad:!s.ok}">
          <span>{{ s.name }}{{ s.ok?'':' · 失败' }}</span>
          <progress :value="s.ms" :max="Math.max(1,t.ms)" :aria-label="s.name+'耗时占比'"></progress>
          <span>{{ s.ms }} ms</span>
          <span>{{ !s.model?'本地工具':s.input<0?'用量未知':'输入 '+s.input+' · 输出 '+s.output }}</span>
        </div>
      </details>
    </template>
  </details>
</template>
<style scoped>
table{width:100%;text-align:left;font-size:13px;border-collapse:collapse}
th,td{padding:6px 2px;border-bottom:1px solid var(--line)}
.monitor{background:#fff9;border:1px solid var(--line);padding:12px 16px;margin:14px 0;font-size:14px;line-height:1.7}
summary,button{cursor:pointer;color:var(--red);font-weight:600}
.bar,.step{display:flex;gap:12px;align-items:center;flex-wrap:wrap;margin:10px 0;font-size:13px}
.bar,small,.tiles{color:var(--quiet);overflow-wrap:anywhere}
button{margin-left:auto}
input{background:white;border:1px solid var(--line);padding:5px;width:84px}
.tiles,.checks{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:8px;font-size:13px}
.tiles div{background:var(--paper);padding:12px}
b{display:block;font-size:21px;color:var(--ink);font-variant-numeric:tabular-nums}
.row{border-top:1px solid var(--line);margin:10px 0;padding:10px 0}
.checks{grid-template-columns:repeat(auto-fit,minmax(min(100%,260px),1fr));color:#225d56;margin:8px 0}
.bad{color:var(--red)}
progress{width:100%;height:8px;accent-color:#225d56}
.step progress{flex:1;min-width:60px}
.step span:first-child{min-width:6em}
</style>
