<script setup lang="ts">
import { ref, computed } from 'vue'
import type {Roster} from './timeline'
import Profile from './Profile.vue'
const profile=ref<InstanceType<typeof Profile>>()
import Review from './Review.vue'
import { hero, icon } from './data'
defineEmits<{brief:[ally:string,enemy:string]}>()
type Game = {
  mapId:number; roster:Roster; id:string; player:number; rival:number; started:number; seconds:number; queue:number; champion:string; opponent:string
  role:string; win:boolean; kills:number; deaths:number; assists:number; cs:number
}
const roles:Record<string,string> = {TOP:'上路',JUNGLE:'打野',MIDDLE:'中路',BOTTOM:'下路',UTILITY:'辅助'}
const modes:Record<number,string> = {420:'单双排',440:'灵活排位',450:'极地大乱斗',400:'匹配征召',430:'匹配'}
const riotId = ref('')
const queue = ref(0)
const busy = ref(false)
const error = ref('')
const result = ref<{games:Game[];skipped:number}>()
const wins = computed(() => result.value?.games.filter(g=>g.win).length || 0)
const championId = (raw:string) => raw === 'FiddleSticks' ? 'Fiddlesticks' : raw
async function search() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  result.value = undefined
  try {
    const res = await fetch('/api/v1/riot/history',{
      method:'POST',headers:{'Content-Type':'application/json'},
      body:JSON.stringify({riotId:riotId.value.trim(),queue:queue.value})
    })
    const data = await res.json()
    if (!res.ok) error.value = data.error || '战绩查询失败，请稍后再试。'
    else result.value = {...data,games:data.games.map((g:Game)=>({
      ...g,champion:championId(g.champion),opponent:championId(g.opponent)
    }))}
  } catch {
    error.value = '无法连接战绩服务，请启动 riot.command 并通过本地服务打开页面。'
  } finally { busy.value = false }
}
</script>

<template>
  <section>
    <form @submit.prevent="search" @input="result=undefined; error=''">
      <input v-model="riotId" aria-label="Riot ID" placeholder="游戏名#标签" required maxlength="129" :disabled="busy" />
      <select v-model="queue" aria-label="对局类型" :disabled="busy">
        <option :value="420">单双排</option><option :value="440">灵活排位</option><option :value="0">所有模式</option>
      </select>
      <button class="btn primary" :disabled="busy || !riotId.trim()">{{ busy ? '正在查询…' : '查询战绩' }}</button>
    </form>
    <small>从所选模式最近 5 场亚洲赛区对局中筛选日服（JP1）。首次使用请运行 riot.command，密钥只在终端输入。</small>
    <p role="alert" v-if="error">{{ error }}</p>
    <template v-if="result">
      <Profile ref="profile" :account="riotId" />
      <p v-if="result.skipped">有 {{ result.skipped }} 场详情缺失，未计入统计。</p>
      <p role="status" v-if="!result.games.length">没有可展示的日服对局，试试其他模式。</p>
      <h2 v-else>{{ wins }} 胜 · {{ result.games.length-wins }} 负</h2>
      <article v-for="g in result.games" :key="g.id">
        <div>
          <b :class="{win:g.win}">{{ g.win ? '胜利' : '失败' }}</b>　{{ modes[g.queue] || '队列 '+g.queue }}
          <small>{{ new Date(g.started).toLocaleDateString() }} · {{ Math.floor(g.seconds/60) }}分{{ g.seconds%60 }}秒</small>
        </div>
        <div class="player">
          <img v-if="hero(g.champion)" :src="icon(g.champion)" alt="" />
          <div>{{ hero(g.champion)?.name || g.champion }}<small>{{ roles[g.role] || '位置未知' }}</small></div>
        </div>
        <div>{{ g.kills }} / {{ g.deaths }} / {{ g.assists }}<small>补刀 {{ g.cs }} · {{ g.seconds ? (g.cs*60/g.seconds).toFixed(1) : '—' }} / 分</small></div>
        <div v-if="g.opponent">对位 · {{ hero(g.opponent)?.name || g.opponent }}
          <button v-if="hero(g.champion) && hero(g.opponent) && g.champion!==g.opponent"
            @click="$emit('brief',g.champion,g.opponent)">查看作战卡 →</button>
        </div>
        <Review v-if="g.player>0 && g.player<=10" :game="g" :samples="profile?.rows ?? []" :included="profile?.rows.some(r=>r.id===g.id)" @save-profile="profile?.add($event)" />
      </article>
    </template>
  </section>
</template>

<style scoped>
form,.player{display:flex;gap:12px;align-items:center}
form{flex-wrap:wrap;margin-bottom:12px}
input{border:1px solid var(--line);padding:10px;width:min(100%,300px);flex:none}
input:focus{border-color:var(--red)}
small{display:block;color:var(--quiet)}
p,h2{margin:20px 0}
article{display:grid;grid-template-columns:repeat(4,1fr);align-items:center;padding:18px 0;border-top:1px solid var(--line);gap:16px}
b,article > div > button,[role=alert]{color:var(--red)}
.win{color:#147263}
article > div > button{display:block;font-size:13px}
img{width:42px;border-radius:5px}
@media(max-width:760px){article{grid-template-columns:1fr 1fr;font-size:14px}}
</style>
