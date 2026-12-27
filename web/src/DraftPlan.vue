<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {capabilities,hero,icon,lanes,type Match} from './data'
import {draftPayload} from './draftPlan'
import {member,focuses} from './pool'
import {reminders,unsaved} from './training'
import Practice from './Practice.vue'

type Plan={
  jungle:string;laneAdvice:string;strength:string;risk:string;win:string;fight:string
  items:string[];gear:string;adjust:string
  card:{matchup:Match|null;threat:{why:string;reply:string}|null;counter:{plan:string;risk:string}|null
    opening:string;combo:string;mistake:string;levels:string[];rune:string;gank:string|null}
}
type Advice={text:string;error:string;truncated:boolean;inputTokens:number;outputTokens:number}
const props=defineProps<{ally:string;enemy:string;lane:number;allies:string[];opponents:string[]}>()
defineEmits<{unlock:[]}>()
const choice=ref<string>()
watch(()=>[...props.opponents],ids=>{
  if(choice.value && !ids.includes(choice.value)) choice.value=undefined
},{flush:'sync'})
const snapshot=computed(()=>draftPayload(props.ally,props.enemy,props.lane,props.allies,props.opponents,choice.value,id=>hero(id).roles))
const jungler=computed({get:()=>snapshot.value.jungler,set:(id:string)=>{choice.value=id}})
const plan=ref<Plan>(),advice=ref<Advice>()
const retry=ref(0),failed=ref(false),busy=ref(false),error=ref('')
let generation:AbortController|undefined
async function post(path:string,signal:AbortSignal){
  const response=await fetch('/api/v1/draft/'+path,{method:'POST',signal,
    headers:{'Content-Type':'application/json',...(path==='analysis'?{'X-RiftMind-Cloud':'1'}:{})},
    body:JSON.stringify(snapshot.value)})
  if(!response.ok) throw Error()
  return response.json()
}
watch([snapshot,retry],async (_,__,cleanup)=>{
  const controller=new AbortController()
  const timer=setTimeout(()=>controller.abort(),8000)
  let active=true
  cleanup(()=>{active=false;clearTimeout(timer);controller.abort();generation?.abort();generation=undefined})
  plan.value=undefined;advice.value=undefined;busy.value=false;failed.value=false;error.value=''
  try {
    const result=await post('brief',controller.signal)
    if(active) plan.value=result
  } catch {if(active) failed.value=true}
  finally {clearTimeout(timer)}
},{immediate:true})
async function analyze(){
  if(busy.value || !plan.value || advice.value) return
  const controller=new AbortController()
  generation=controller
  busy.value=true
  error.value=''
  const timer=setTimeout(()=>controller.abort(),35000)
  try {
    const result:Advice=await post('analysis',controller.signal)
    if(generation!==controller) return
    if(result.error) error.value=result.error
    else if(result.text) advice.value=result
    else throw Error()
  } catch {
    if(generation===controller) error.value='云端分析未完成，本地作战卡仍可使用。'
  } finally {
    clearTimeout(timer)
    if(generation===controller){busy.value=false;generation=undefined}
  }
}
</script>

<template>
  <section class="strategy" aria-label="本局作战卡">
    <div class="top">
      <small>本局作战卡 · {{ lanes[lane] }} · 已确认</small>
      <button class="btn" @click="$emit('unlock')">重新选人</button>
    </div>
    <div class="match">
      <img :src="icon(ally)" alt="">{{hero(ally).name}} <i>VS</i>
      <img :src="icon(enemy)" alt="">{{hero(enemy).name}}
      <label>敌方打野
        <select v-model="jungler">
          <option value="">暂未确定</option>
          <option v-for="id in opponents" :key="id" :value="id">{{hero(id).name}}</option>
        </select>
        <small v-if="snapshot.inferred">按位置推测，可修改</small>
      </label>
    </div>
    <small>我方 {{allies.length+1}}/5 · 敌方 {{opponents.length+1}}/5　仅按已选英雄分析，能力标签不代表实际分路或胜率。</small>
    <p v-if="failed" role="alert">作战卡加载失败，请确认后端已重启。 <button class="btn" @click="retry++">重试</button></p>
    <p v-else-if="!plan" role="status">正在整理双方阵容…</p>
    <template v-else>
      <div class="goal"><b>本局取胜关键</b><p>{{plan.win}}</p></div>
      <section class="cloud" aria-live="polite">
        <template v-if="advice">
          <h3>DeepSeek · 本局战术建议</h3>
          <p>{{advice.text}}</p>
          <small v-if="advice.truncated">已到输出上限，内容可能不完整。</small>
          <small v-if="advice.inputTokens>=0">输入 {{advice.inputTokens}} / 输出 {{advice.outputTokens}} tokens</small>
        </template>
        <template v-else-if="capabilities?.deepseek">
          <button class="btn primary" :disabled="busy" @click="analyze">{{busy?'正在分析…':'请 DeepSeek 综合分析'}}</button>
          <small>点击后发送本局位置、双方英雄、打野判断和作战卡攻略，按用量计费。修改阵容后需重新点击。</small>
          <p role="alert" v-if="error">{{error}}</p>
        </template>
        <small v-else>用 deepseek.command 启动可开启 AI 综合分析。当前使用本地攻略。</small>
      </section>
      <div class="grid">
        <section>
          <h3>对线分析</h3>
          <small v-if="plan.card.levels.length">{{plan.card.levels.join(' → ')}} · {{plan.card.rune}}</small>
          <template v-if="plan.card.matchup">
            <p v-for="(step,i) in plan.card.matchup.steps" :key="i"><b>{{focuses[i]}}</b>　{{step}}</p>
          </template>
          <template v-else>
            <p v-if="plan.laneAdvice">{{plan.laneAdvice}}</p>
            <p v-if="plan.card.threat">{{plan.card.threat.why}}{{plan.card.threat.reply}}</p>
            <p v-if="plan.card.counter">{{plan.card.counter.plan}}{{plan.card.counter.risk}}</p>
            <p v-if="plan.card.opening">{{plan.card.opening}}</p>
            <small>暂无分阶段对位攻略，以上为打法提示。</small>
          </template>
          <p v-if="plan.card.combo"><b>连招</b>　{{plan.card.combo}}</p>
          <p v-if="plan.card.mistake"><b>易错点</b>　{{plan.card.mistake}}</p>
        </section>
        <section>
          <h3>阵容分析</h3>
          <p><b>我方</b>　{{plan.strength}}</p>
          <p><b>敌方</b>　{{plan.risk}}</p>
          <h3>防抓 · {{plan.jungle}}</h3>
          <p>{{plan.card.gank || (snapshot.jungler?'暂无专属防抓攻略。':'可从已录入的敌方其他英雄中指定打野。')}}<template v-if="!plan.card.gank">推线前先确认河道视野，敌方打野未露头时留好撤退路线。</template></p>
        </section>
        <section><h3>团战配合</h3><p>{{plan.fight || '缺少团战攻略，暂时无法判断进场顺序。'}}</p></section>
        <section>
          <h3>出装调整</h3>
          <p v-if="plan.items.length"><b>参考路线</b>　{{plan.items.join(' → ')}}</p>
          <p>{{plan.gear}}</p><p><b>本局调整</b>　{{plan.adjust}}</p>
        </section>
      </div>
      <p v-if="member(ally)?.note">我的提醒 · {{member(ally)?.note}}</p>
      <div v-for="g in reminders(ally,enemy)" :key="g.id">训练 · {{g.topic}}　{{g.text}}<Practice :goal="g" /></div>
      <p v-if="unsaved" role="alert">训练记录未能读写，刷新后可能丢失。</p>
    </template>
  </section>
</template>

<style scoped>
.strategy{scroll-margin-top:70px;border-top:1px solid var(--line);padding:18px 0;line-height:1.65;font-size:15px}
.top,.match,label,.cloud{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.top{justify-content:space-between}
.match{font-size:23px;font-weight:650;margin:10px 0}
img{width:42px;border-radius:4px}
i,label,small{font-size:14px;color:var(--quiet);font-style:normal;font-weight:400}
label{margin-left:auto}
.goal{margin:16px 0;padding:12px 18px;border-left:3px solid var(--red);background:#bf392a09}
b{color:var(--red)}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:12px 36px}
.grid section{border-top:1px solid var(--line)}
h3{font-size:17px;margin:14px 0 6px}
p{white-space:pre-line;margin:6px 0}
.cloud{margin-bottom:18px}
.cloud p{width:100%}
@media(max-width:720px){.grid{grid-template-columns:1fr}label{width:100%}.match{font-size:19px}}
</style>
