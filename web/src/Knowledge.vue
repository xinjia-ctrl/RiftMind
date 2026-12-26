<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { hero, icon, request } from './data'

type Hit = { id: string; kind: string; hero: string; other: string | null; title: string; text: string }
type Result = { patch: string; mode: string; total: number; hits: Hit[]; ranks: Record<string,{ keyword:number|null; vector:number|null; reason:string }> }
const props = defineProps<{ query: string }>()
const emit = defineEmits<{ ask: [q:string]; battle: [ally:string,enemy:string]; detail: [id:string,tab:number] }>()
const kinds = ['打法','连招','团战','出装','符文','加点','禁用','反选','防抓','对线']
const examples = ['纳尔打青钢影六级后', '盲僧怎么防抓', '谁克制蒙多', '兰博团战']
const kind = ref('')
const keywordOnly=ref(false)
const retry = ref(0)
const result = ref<Result>()
const error = ref(false)
const mode = computed(() => result.value?.mode === 'hybrid' ? '关键词 + 向量'
  : result.value?.mode === 'indexing' ? '正在建立向量索引，暂用关键词'
  : result.value?.mode === 'empty' ? '未匹配' : '关键词检索')
function example(text:string) {
  kind.value = ''
  emit('ask',text)
}
watch([() => props.query.trim(),kind,keywordOnly,retry], ([q,type,only],_,cleanup) => {
  result.value = undefined
  error.value = false
  if (!q) return
  let active = true
  const timer = setTimeout(async () => {
    try {
      const data = await request<Result>('/api/v1/knowledge?' + new URLSearchParams({q,kind:type,keywordOnly:String(only)}))
      if (active) result.value = data
    } catch {
      if (active) error.value = true
    }
  },300)
  cleanup(() => { active=false; clearTimeout(timer) })
}, {immediate:true})
</script>

<template>
  <section class="knowledge">
    <div class="barline">
      <label>攻略类型
        <select v-model="kind">
          <option value="">全部</option>
          <option v-for="k in kinds" :key="k">{{ k }}</option>
        </select>
      </label>
      <label><input type="checkbox" v-model="keywordOnly"> 仅用关键词</label>
      <small v-if="result">资料版本 {{ result.patch }}　·　{{ result.total }} 条知识　·　{{ mode }}</small>
    </div>
    <div class="examples">
      <span>试试</span>
      <button v-for="text in examples" :key="text" @click="example(text)">{{ text }}</button>
    </div>
    <div v-if="!query.trim()" class="empty">输入英雄、对局或问题，查找攻略原文。双英雄按我方在前、对手在后搜索。</div>
    <p v-else-if="error" role="alert">检索失败，请确认本地服务已启动，输入包含文字或数字。 <button @click="retry++">重试</button></p>
    <p v-else-if="!result" role="status">正在查找攻略…</p>
    <template v-else>
      <p v-if="!result.hits.length">未找到对应条目。试试切换攻略类型或只搜一位英雄。</p>
      <article v-for="hit in result.hits" :key="hit.id">
        <img :src="icon(hit.hero)" alt="" />
        <div>
          <small>{{ hit.kind }}　/　{{ hero(hit.hero).name }}</small>
          <h3>{{ hit.title }}</h3>
          <p>{{ hit.text }}</p>
          <div v-if="result.ranks?.[hit.id]" class="rank">
            <span v-if="result.ranks[hit.id].keyword">关键词第 {{ result.ranks[hit.id].keyword }} 名</span>
            <span v-if="result.ranks[hit.id].vector">向量第 {{ result.ranks[hit.id].vector }} 名</span>
            <span v-if="result.ranks[hit.id].reason">{{ result.ranks[hit.id].reason }}</span>
          </div>
          <button v-if="hit.kind==='对线' && hit.other" @click="emit('battle',hit.hero,hit.other)">查看对线原文 →</button>
          <button v-else @click="emit('detail',hit.hero,['出装','符文','加点'].includes(hit.kind) ? 1 : 0)">查看英雄攻略 →</button>
        </div>
      </article>
    </template>
  </section>
</template>

<style scoped>
.rank{display:flex;gap:12px;flex-wrap:wrap;color:#225d56;font-size:13px;margin-top:8px}
.knowledge{max-width:980px}
.barline,.examples,article{display:flex;gap:18px;align-items:center}
.barline,.examples{flex-wrap:wrap;gap:12px 24px}
.barline{padding:12px 0;border-block:1px solid var(--line);justify-content:space-between}
small,.examples{color:var(--quiet);font-size:14px}
select{margin-left:8px}
.examples{margin:18px 0 30px}
article{align-items:flex-start;border-top:1px solid var(--line);padding:18px 0}
img{width:50px;height:50px;background:#e5e2d9;border-radius:4px}
h3{font-size:18px;margin:4px 0}
button{font-size:14px;color:var(--red)}
button:hover{text-decoration:underline}
article button{margin-top:10px}
@media(max-width:540px){article{gap:12px}img{width:34px;height:34px}}
</style>
