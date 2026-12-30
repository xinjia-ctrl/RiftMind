// Local, opt-in evaluation. No credentials, match identifiers or free text in reports.
import {evidence,patchNote} from './src/timeline.ts'
import {pathToFileURL} from 'node:url'

const origin='http://127.0.0.1:8098'
async function post(path,body,cloud=false){
  const r=await fetch(origin+'/api/v1/'+path,{method:'POST',redirect:'error',
    headers:{Origin:origin,'Content-Type':'application/json',...(cloud?{'X-RiftMind-Cloud':'1'}:{})},
    body:JSON.stringify(body),signal:AbortSignal.timeout(cloud?180000:60000)})
  if(!r.ok)throw Error(path+' HTTP '+r.status)
  if(!cloud)return r.json()
  return (await r.text()).trim().split(/\r?\n\r?\n/).map(block=>{
    const match=block.match(/^event: (\w+)\r?\ndata: (.+)$/)
    if(!match)throw Error('Invalid event stream')
    return {type:match[1],data:JSON.parse(match[2])}
  })
}

function aligned(game,id){
  if(!game||typeof id!=='string')return false
  const [hero,kind,other]=id.split('/')
  return hero===(game.champion==='FiddleSticks'?'Fiddlesticks':game.champion) &&
    !!kind && (kind!=='vs'||(!!other && other===game.opponent))
}

export function cloudChecks(games,events){
  const all=type=>events.filter(e=>e.type===type).map(e=>e.data)
  const cards=all('card'),citations=all('citation'),done=all('done'),usage=all('usage')
  const rows=all('report')[0]?.rows??[]
  const selected=cards.find(c=>c.number===citations[0])
  const summary={
    completed:events.at(-1)?.type==='done' && done.length===1 && !all('error').length,
    usageEvents:usage.length,
    tokens:usage.length && usage.every(pair=>pair.length===2 && pair.every(n=>Number.isInteger(n)&&n>=0))?
      usage.reduce(([a,b],[x,y])=>[a+x,b+y],[0,0]):null,
    fallback:all('step').some(step=>/回退|采用本地/.test(step)),
    rows:rows.length,consistentRows:rows.filter(row=>{
      const game=games[row.number-1]
      return game && game.win===row.win && game.deaths===row.deaths
    }).length,
    cards:cards.length,alignedCards:cards.filter(c=>aligned(games[c.number-1],c.source)).length,
    versionWarnings:cards.filter(c=>patchNote(games[c.number-1]?.gamePatch,c.patch)).length,
    citedCandidate:!!selected && citations.length===1 && !!selected.exercise && selected.exercise===done[0],
    hasCheckpoint:/核对|记录|统计|比较|检查/.test(done[0]??'')
  }
  summary.passed=summary.completed && !summary.fallback && usage.length===2 && rows.length>0 &&
    new Set(rows.map(r=>r.number)).size===rows.length && summary.rows===summary.consistentRows &&
    summary.cards===summary.alignedCards && summary.citedCandidate && summary.hasCheckpoint
  return summary
}

export async function evaluate(riotId,cloud=false,send=post){
  if(!riotId?.trim())throw Error('Missing Riot ID')
  const {games,snapshot,skipped}=await send('riot/history',{riotId:riotId.trim(),queue:0})
  const seen=new Set()
  const local={returned:games.length,skipped,rift:0,insufficientSamples:0,eligible:0,deathCountsMatch:0,
    advised:0,aligned:0,versionWarnings:0,hasCheckpoint:0,failed:0}
  for(const g of games){
    if(g.mapId!==11||!g.id||!g.roster?.[g.player]||seen.has(g.id))continue
    seen.add(g.id)
    local.rift++
    try{
      const timeline=await send('riot/review',{id:g.id,player:g.player,rival:g.rival})
      if(timeline.points.length<2){local.insufficientSamples++;continue}
      local.eligible++
      if(timeline.deaths.length===g.deaths)local.deathCountsMatch++
      const result=await send('coach/review',evidence(g,timeline,[]).summary)
      const {source,action}=result.advice
      if(!action?.trim())continue
      local.advised++
      if(aligned(g,source.id))local.aligned++
      if(patchNote(g.gamePatch,result.patch))local.versionWarnings++
      if(/核对|记录|统计|比较|检查/.test(action))local.hasCheckpoint++
    }catch(err){
      local.failed++
      if(/HTTP (401|403|429)$/.test(err.message))throw err
    }
  }
  local.passed=local.eligible>0 && local.failed===0 && local.eligible===local.aligned &&
    local.deathCountsMatch===local.eligible && local.hasCheckpoint===local.eligible
  const result={time:new Date().toISOString(),scope:'recent-five structural checks only',local}
  if(cloud && local.passed && snapshot){
    // One POST, no retries. Normal planner and training selection, never ReAct.
    const events=await send('coach/agent',{snapshot,react:false,
      question:'请对比最近对局，结合首次阵亡和资源时间线，给我一项下局可以核对的练习。'},true)
    result.cloud=cloudChecks(games,events)
  }
  return result
}

if(process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href){
  const flags=process.argv.slice(2)
  if(flags.length>1||flags.some(f=>f!=='--cloud-once'))throw Error('Usage: node web/quality.mjs [--cloud-once]')
  let input=''
  for await(const chunk of process.stdin)input+=chunk
  try{
    const result=await evaluate(input,flags.length===1)
    console.log(JSON.stringify(result,null,2))
    if(!result.local.passed || (flags.length && !result.cloud?.passed))process.exitCode=1
  }catch(e){
    console.error(/^[a-z/]+ HTTP \d+$/.test(e.message)?e.message:'评测未完成，请检查输入与服务状态。未自动重试。')
    process.exitCode=1
  }
}
