import type { Sample } from './timeline'

export const positions:Record<string,string> = {
  TOP:'上路',JUNGLE:'打野',MIDDLE:'中路',BOTTOM:'下路',UTILITY:'辅助'
}
export const metricNames={safe:'前 10 分钟零阵亡',gold:'10 分钟对位经济差',cs:'10 分钟对位补刀差',
  kp:'参团率',ready:'资源争夺前 60 秒零阵亡'}
export type Metric=keyof typeof metricNames
export const counted=(metric:Metric)=>metric==='safe'||metric==='ready'
export function formatMetric(metric:Metric,n:number){
  if(counted(metric)) return n+'/3 场'
  if(metric==='kp') return n+'%'
  return (n>0?'+':'')+n+(metric==='gold'?' 金':' 刀')
}
export function valueOfGame(g:Sample,m:Metric):number|null{
  if(!g.hasTen && g.gap==null) return null
  if(m==='safe') return Number(!g.early)
  if(m==='ready') return (g.objectives??0)>0 && typeof g.exposed==='boolean'?Number(!g.exposed):null
  const n=m==='kp'?g.kp:m==='cs'?g.csDiff:g.gap
  return n!=null && Number.isInteger(n) && (m!=='kp'||(n>=0&&n<=100))?n:null
}
export function average(m:Metric,values:number[]){
  const total=values.reduce((a,b)=>a+b,0)
  return counted(m)?total:Math.round(total/values.length)
}
