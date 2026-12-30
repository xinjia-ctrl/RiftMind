<script setup lang="ts">
import type {Plan} from './plan'
const props=defineProps<{plan:Plan;row:Plan['results'][number]}>()
const emit=defineEmits<{rate:[plan:Plan,id:string,value?:boolean]}>()
function rate(value?:boolean){ emit('rate',props.plan,props.row.id,value) }
</script>
<template>
  <div class="rating-controls" role="group" :aria-label="'第 '+(plan.results.indexOf(row)+1)+' 场执行反馈'">
    <button type="button" :aria-pressed="row.executed===true" @click="rate(true)">已执行</button>
    <button type="button" :aria-pressed="row.executed===false" @click="rate(false)">未执行</button>
    <button v-if="row.executed!==undefined" type="button" @click="rate()">撤销自评</button>
    <small v-else>未评价</small>
  </div>
</template>
<style scoped>
.rating-controls{display:flex;gap:6px;align-items:center;flex-wrap:wrap}
button{padding:4px 9px;border-radius:6px;color:var(--teal);border:1px solid var(--line);font-size:14px}
button[aria-pressed=true]{background:var(--teal);color:white}
small{color:var(--quiet)}
</style>
