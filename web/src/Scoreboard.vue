<script lang="ts">
import {cdn,request,version} from './data'
type Items=Record<string,{name:string}>
const cache=new Map<string,Promise<Items>>()
function equipment(patch:string) {
  let pending=cache.get(patch)
  if (!pending) {
    pending=request<{data:Items}>(cdn+patch+'/data/zh_CN/item.json')
      .then(r=>r.data).catch(()=>{cache.delete(patch);return {}})
    cache.set(patch,pending)
  }
  return pending
}
</script>
<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {hero,icon} from './data'
import {positions} from './plan'
import type {Roster} from './timeline'
import {board} from './scoreboard'

const props=defineProps<{game:{player:number;rival:number;roster:Roster;win:boolean}}>()
const open=ref(false)
const items=ref<Items>({})
const broken=ref(new Set<number>())
const result=computed(()=>board(props.game.roster,props.game.player,props.game.rival))
const labels={gold:'经济',cs:'补刀',damage:'英雄伤害'}
const champ=(id:string)=>id==='FiddleSticks'?'Fiddlesticks':id
const itemName=(id:number)=>items.value[id]?.name || '装备 '+id
const number=(n:number|null|undefined)=>n==null?'—':n.toLocaleString('zh-CN')
watch([open,version],async ([active,patch],_,cleanup)=>{
  if (!active) return
  let current=true
  cleanup(()=>{current=false})
  items.value={}
  broken.value.clear()
  const data=await equipment(patch)
  if (current) items.value=data
})
</script>

<template>
  <section class="board">
    <button :aria-expanded="open" @click="open=!open">{{ open?'收起双方战绩 ↑':'双方战绩与装备 ↓' }}</button>
    <template v-if="open">
      <div v-if="result.diff" class="comparison">
        <b>结算对位差 · 我方个人减对手</b>
        <span v-for="d in result.diff" :key="d.key">{{ labels[d.key] }}
          <strong :class="{positive:d.value!=null && d.value>0,negative:d.value!=null && d.value<0}">
            {{ d.value!=null && d.value>0?'+':'' }}{{ number(d.value) }}
          </strong>
        </span>
      </div>
      <p v-else>没有唯一可确认的对位，以下只显示结算数据。</p>
      <div class="scroll">
        <table v-for="team in result.teams" :key="team.id">
          <caption :class="{positive:team.own,negative:!team.own}">
            {{ team.own?'我方':result.teams.length===2?'敌方':'队伍 '+team.id }}
            {{ team.own?(game.win?'胜利':'失败'):'' }} · {{ team.players.length }} 人
          </caption>
          <thead><tr><th>英雄 / 位置</th><th>击杀 / 阵亡 / 助攻</th><th>补刀</th><th>经济</th><th>英雄伤害</th><th>装备与饰品</th></tr></thead>
          <tbody>
            <tr v-for="p in team.players" :key="p.id" :class="{mine:p.id===game.player}">
              <th scope="row">
                <img v-if="hero(champ(p.champion))" :src="icon(champ(p.champion))" alt="">
                {{ hero(champ(p.champion))?.name || p.champion }}
                <small>{{ positions[p.score?.role ?? ''] || '未知' }}</small>
                <b v-if="p.id===game.player">我</b><b v-else-if="result.diff && p.id===game.rival">对位</b>
              </th>
              <td>{{ number(p.score?.kills) }} / {{ number(p.score?.deaths) }} / {{ number(p.score?.assists) }}</td>
              <td>{{ number(p.score?.cs) }}</td><td>{{ number(p.score?.gold) }}</td><td>{{ number(p.score?.damage) }}</td>
              <td><div class="items">
                <span v-for="(id,i) in p.score?.items" :key="i" :title="id?itemName(id):id===0?'空槽':'未知'">
                  <img v-if="id && !broken.has(id)" :src="cdn+version+'/img/item/'+id+'.png'"
                    :alt="itemName(id)" @error="id && broken.add(id)">
                  <template v-else>{{ id===0?'':(id ?? '?') }}</template>
                </span>
              </div></td>
            </tr>
          </tbody>
        </table>
      </div>
      <small>补刀含野怪。装备按当前资料版本显示，末格为饰品。空格表示未装备，问号或横线表示数据缺失。</small>
    </template>
  </section>
</template>

<style scoped>
.board{grid-column:1/-1;min-width:0;font-size:14px}
button,.negative{color:var(--red)}
.positive{color:#147263}
.comparison,.items{display:flex;align-items:center;gap:4px}
.comparison{gap:12px 28px;flex-wrap:wrap;background:white;padding:12px 16px;margin-top:12px;border-left:3px solid var(--ink)}
p{margin:12px 0}
.scroll{overflow-x:auto;margin-bottom:8px}
table{border-collapse:collapse;width:100%;white-space:nowrap;font-variant-numeric:tabular-nums}
caption{text-align:left;font-weight:700;font-size:16px;padding:16px 0 6px}
th,td{text-align:right;padding:8px;border-bottom:1px solid var(--line)}
th:first-child{text-align:left;min-width:182px}
th:last-child{text-align:left;width:240px}
small,thead{color:var(--quiet)}
th b,th small{margin-left:6px}
.mine{background:#dcefe9}
img,.items span{width:28px;height:28px;border-radius:4px;vertical-align:middle}
.items span{display:grid;place-items:center;background:#e9e7e1;font-size:10px}
.items span:last-child{margin-left:6px;border-radius:50%;overflow:hidden}
</style>
