import type {Roster} from './timeline'

const lanes=['TOP','JUNGLE','MIDDLE','BOTTOM','UTILITY']
export function board(roster:Roster,player:number,rival:number) {
  const rows=Object.entries(roster).map(([key,p])=>{
    const lane=lanes.indexOf(p.score?.role ?? '')
    return {...p,id:Number(key),order:lane<0?lanes.length:lane}
  }).sort((a,b)=>a.order-b.order || a.id-b.id)
  const me=roster[player]
  if (!me?.team) return {teams:[],diff:null}
  const ids=[...new Set([me.team,...rows.map(p=>p.team)])]
  const teams=ids.map(id=>({id,own:id===me.team,players:rows.filter(p=>p.team===id)}))
  const a=me.score, b=roster[rival]?.score
  if (teams.length!==2 || ids.includes(0) || !a || !b || !lanes.includes(a.role) ||
      a.role!==b.role || me.team===roster[rival].team ||
      teams.some(t=>t.players.filter(p=>p.score?.role===a.role).length!==1)) return {teams,diff:null}
  const diff=(['gold','cs','damage'] as const).map(key=>{
    const mine=a[key], theirs=b[key]
    return {key,value:mine==null || theirs==null ? null : mine-theirs}
  })
  return {teams,diff}
}
