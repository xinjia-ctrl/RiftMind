type Usage={input:number;output:number;models:number;missing:number}
export function estimateCost(s:Usage|undefined,i:number|string,o:number|string){
  if(!s || s.models===s.missing || typeof i!=='number'||typeof o!=='number'||i<0||o<0) return '—'
  const yuan=(s.input*i+s.output*o)/1e6
  return Number.isFinite(yuan)?'¥'+yuan.toFixed(6):'—'
}
