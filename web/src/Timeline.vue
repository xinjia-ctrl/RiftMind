<script setup lang="ts">
import { computed, ref } from 'vue'
import DeathReview from './DeathReview.vue'
import Shop from './Shop.vue'
import GoldTrend from './GoldTrend.vue'
import { hero } from './data'
import { clock, project, side, biggestDrop, dropWindow, type Roster, type Report } from './timeline'
import {reviewMinute,reviewQuestion} from './reviewMinute'
const props=defineProps<{report:Report;game:{player:number;mapId:number;roster:Roster;champion:string;deaths:number;role:string}}>()
const labels:Record<string,string>={DEATH:'阵亡',DRAGON:'小龙',ELDER_DRAGON:'远古巨龙',RIFTHERALD:'峡谷先锋',HORDE:'虚空巢虫',BARON_NASHOR:'纳什男爵',ATAKHAN:'厄塔汗'}
const selected=ref(0)
const drop=computed(()=>biggestDrop(props.report.points))
const minute=computed(()=>{
  const w=dropWindow(props.report.points)
  return w && props.game.mapId===11 ? reviewMinute(props.report,w.from,w.to) : undefined
})
function name(n:number) {
  const raw=props.game.roster[n]?.champion
  if (!raw) return n ? '参与者 '+n : '未记录英雄'
  return hero(raw==='FiddleSticks'?'Fiddlesticks':raw)?.name || raw
}
const rows=computed(()=>props.report.events.map((e,i)=>({
  ...e,i,location:project(e),title:clock(e.seconds)+' · '+(e.kind==='DEATH'?'阵亡':side(e,props.game.player,props.game.roster)+' · '+labels[e.kind])
})))
const active=computed(()=>rows.value[selected.value])
const list=ref<HTMLElement>()
function locate(i:number) {
  selected.value=i
  list.value?.children[i]?.scrollIntoView({block:'nearest'})
}
defineExpose({locate})
</script>
<template>
  <GoldTrend v-if="game.mapId===11" :report="report" :game="game" :titles="rows.map(r=>r.title)" @locate="locate" />
  <h3>阵亡与资源时间线</h3>
  <p v-if="drop">前 15 分钟内回看 {{ drop.interval }}，这段时间相对对位的经济减少了 {{ drop.drop }} 金。</p>
  <section class="minute" v-if="minute" aria-label="分钟复盘">
    <strong>{{ minute.interval }} · 区间内相邻分钟采样最大回落</strong>
    <p>对位经济差下降 {{ minute.drop }} 金。<span v-if="minute.own!=null">你补了 {{ minute.own }} 刀<template v-if="minute.opponent!=null">，对手补了 {{ minute.opponent }} 刀</template>。</span>本段记录到 {{ minute.deaths.length }} 次阵亡。</p>
    <p v-if="minute.buys">{{ minute.times.join('、') }} · {{ minute.buys }} 笔未撤销的购买</p>
    <button v-for="r in minute.resources" :key="r.index" type="button" @click="locate(r.index)">
      {{ r.after?'随后 30 秒内':'区间内' }} · {{ rows[r.index].title }} ↗
    </button>
    <p>{{ reviewQuestion(minute,game.role) }}</p>
  </section>
  <p v-if="!rows.length">未记录到阵亡或史诗野怪击杀事件。</p>
  <div v-else class="events">
    <div v-if="game.mapId===11">
      <div class="map" aria-label="峡谷位置示意图">
        <svg viewBox="0 0 100 100" aria-hidden="true">
          <rect width="100" height="100" fill="#203c36"/>
          <path d="M2 2L98 98" stroke="#35777d" stroke-width="8"/>
          <path d="M8 92V18Q8 8 18 8H92V82Q92 92 82 92ZM8 92L92 8" fill="none" stroke="#a69b72" stroke-width="4"/>
          <g fill="#132a2d" stroke="#66999c"><circle cx="33" cy="31" r="5"/><circle cx="66" cy="70" r="5"/></g>
          <circle cx="8" cy="92" r="5" fill="#80c2ff"/><circle cx="92" cy="8" r="5" fill="#fd9d8b"/>
        </svg>
        <template v-for="r in rows" :key="r.i">
          <button v-if="r.location" :style="r.location" :class="{death:r.kind==='DEATH',on:r.i===selected}"
            :aria-label="r.title" :title="r.title" @click="locate(r.i)">{{ r.i+1 }}</button>
        </template>
      </div>
      <small>峡谷示意图 · 红色为阵亡，金色为资源。{{ active.location ? '坐标 '+active.x+' / '+active.y : '本事件无可用坐标' }}</small>
    </div>
    <div class="list" ref="list">
      <button v-for="r in rows" :key="r.i" :aria-pressed="selected===r.i" @click="selected=r.i">
        <strong>{{ r.i+1 }}　{{ r.title }}</strong>
        <span>{{ r.kind==='DEATH'?'击杀者':'拿下者' }} · {{ name(r.killer) }}</span>
        <span v-if="r.assists.length">助攻 · {{ r.assists.map(name).join('、') }}</span>
      </button>
    </div>
  </div>
  <small>事件按时间排列。击杀记录无法判定谁先开团，也无法确认阵亡是否导致资源丢失。</small>
  <DeathReview v-if="game.mapId===11" :game="game" :report="report" :selected="selected"
    :names="name" :labels="labels" @locate="locate" />
  <Shop v-if="game.mapId===11" :trades="report.trades" :event="active" />
</template>
<style scoped>
h3{font-size:15px;margin:15px 0 6px}
.events{display:flex;gap:22px;margin:12px 0;flex-wrap:wrap}
.map{width:min(255px,65vw);aspect-ratio:1;position:relative;margin:12px}
svg{display:block;border-radius:8px}
.map button{position:absolute;transform:translate(-50%,-50%);background:#f9d47a;border-radius:50%;width:22px;height:22px;font:bold 12px system-ui;color:#25241e}
.map .death{background:#b83528;color:white}
.map .on{outline:3px solid white;z-index:1}
.list{flex:1 1 260px;max-height:300px;overflow:auto}
.list button{display:block;width:100%;text-align:left;border-bottom:1px solid var(--line);padding:8px 12px}
.list button[aria-pressed=true]{background:#eee8db;box-shadow:inset 3px 0 var(--red)}
.minute{margin:12px 0;padding:12px 16px;background:var(--paper);border-left:3px solid var(--red)}
.minute p{margin:6px 0}
.minute button{color:var(--red);text-decoration:underline;cursor:pointer;margin-right:14px}
.list span,small{display:block;font-size:13px;color:var(--quiet)}
</style>
