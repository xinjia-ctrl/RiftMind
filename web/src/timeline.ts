export type PickInfo={champion:string;team:number}
export type Roster=Record<number,PickInfo>
export type Moment={seconds:number;kind:string;killer:number;team:number;assists:number[];x:number|null;y:number|null}
export type Point={seconds:number;gold:number;cs:number;jungle:number;goldDiff:number|null;csDiff:number|null}
export type Report={points:Point[];deaths:number[];events:Moment[]}
export const clock=(s:number)=>Math.floor(s/60)+':'+String(s%60).padStart(2,'0')
export function side(e:Moment,player:number,roster:Roster) {
  const team=e.team || roster[e.killer]?.team
  const own=roster[player]?.team
  return !team || !own ? '归属未知' : team===own ? '我方' : '敌方'
}
export function project(e:Moment) {
  if (e.x==null || e.y==null || e.x<0 || e.y<0 || e.x>15000 || e.y>15000) return null
  return {left:e.x/150+'%',top:(15000-e.y)/150+'%'}
}
export function biggestDrop(points:Point[]) {
  let drop=0, interval=''
  for (let i=1;i<points.length;i++) {
    const a=points[i-1], b=points[i]
    if (a.goldDiff!=null && b.goldDiff!=null && a.goldDiff-b.goldDiff>drop) {
      drop=a.goldDiff-b.goldDiff
      interval=clock(a.seconds)+'–'+clock(b.seconds)
    }
  }
  return interval ? {interval,drop} : null
}

export type Sample={hasTen?:boolean;id:string;started:number;role:string;champion:string;early:boolean;gap:number|null;multi:number}
export function mergeSamples(rows:Sample[],sample:Sample) {
  return [sample,...rows.filter(r=>r.id!==sample.id)].sort((a,b)=>b.started-a.started).slice(0,50)
}
export function summarize(rows:Sample[]) {
  const gaps=rows.flatMap(r=>r.gap==null?[]:[r.gap])
  return {
    count:rows.length,early:rows.filter(r=>r.early).length,
    multi:rows.filter(r=>r.multi>0).length,compared:gaps.length,
    gap:gaps.length?Math.round(gaps.reduce((a,b)=>a+b,0)/gaps.length):null
  }
}
