<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {equipment,type Items} from './equipment'
import {cdn,version} from './data'
import {clock} from './timeline'
import {beforeEvent,milestones,type Trade} from './shop'

const props=defineProps<{trades?:Trade[]|null;event?:{seconds:number;title:string}}>()
const items=ref<Items>({})
const broken=ref(new Set<number>())
const labels={BUY:'购买',SELL:'出售',UNDO_BUY:'撤销购买',UNDO_SELL:'撤销出售'}
const rows=computed(()=>props.trades ?? [])
const major=computed(()=>milestones(rows.value,items.value))
const prior=computed(()=>props.event?beforeEvent(rows.value,props.event.seconds):[])
const time=(t:Trade)=>clock(Math.floor(t.ms/1000))
const name=(t:Trade)=>items.value[t.item]?.name || '装备 #'+t.item
watch([version,()=>rows.value.length>0],async ([patch,hasRows],_,cleanup)=>{
  if (!hasRows) return
  let active=true
  cleanup(()=>{active=false})
  broken.value.clear()
  items.value={}
  const data=await equipment(patch)
  if (active) items.value=data
},{immediate:true})
</script>

<template>
  <div class="shop">
    <h3>装备购买时间线</h3>
    <p v-if="!rows.length">{{ trades==null?'旧报告未收录购买记录，请重新查询单局复盘。':'未读取到本人的购买、出售或撤销记录。' }}</p>
    <template v-else>
      <div class="track" v-if="major.length">
        <b>大件首次购入</b>
        <span v-for="t in major" :key="t.item">
          <img v-if="!broken.has(t.item)" :src="cdn+version+'/img/item/'+t.item+'.png'" alt="" @error="broken.add(t.item)">
          {{ time(t) }} · {{ name(t) }}
        </span>
      </div>
      <div v-if="event" class="track prior">
        <b>{{ event.title }} 前</b>
        <span v-for="(t,i) in prior" :key="i">{{ time(t) }} · {{ name(t) }}</span>
        <span v-if="!prior.length">暂无更早的有效购买记录</span>
      </div>
      <details>
        <summary>全部交易 · {{ rows.length }} 条</summary>
        <ol>
          <li v-for="(t,i) in rows" :key="i" :class="{cancelled:t.undone}">
            <time>{{ time(t) }}</time>
            <span>{{ labels[t.kind] }}</span>
            <span>{{ name(t) }}</span>
            <small v-if="t.undone">已撤销</small>
            <small v-else-if="t.kind.startsWith('UNDO') && !t.matched">未找到原交易</small>
          </li>
        </ol>
      </details>
      <small>按当前资料总价 ≥ 2000 金标记大件。选中上方事件可查看此前最近三笔未撤销购买，不含同秒交易。合成、消耗和出售会改变背包，购买记录仅供回看。</small>
    </template>
  </div>
</template>
<style scoped>
.shop{border-top:1px solid var(--line);margin:16px 0;padding-top:12px;font-size:14px}
h3{font-size:15px;margin-bottom:8px}
.track,.track span{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.track{gap:8px 18px;margin:10px 0}
.prior{padding:10px;background:var(--paper);border-left:3px solid #147263}
img{width:28px;border-radius:4px}
summary{color:var(--red);cursor:pointer}
ol{padding:0;margin:8px 0;max-height:330px;overflow:auto}
li{display:grid;grid-template-columns:50px 64px 1fr auto;gap:6px;padding:6px 0;border-bottom:1px solid var(--line)}
time{font-variant-numeric:tabular-nums}
small,.cancelled{color:var(--quiet)}
.shop>small{display:block;margin-top:8px}
</style>
