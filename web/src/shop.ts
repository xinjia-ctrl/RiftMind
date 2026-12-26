export type Trade={ms:number;kind:'BUY'|'SELL'|'UNDO_BUY'|'UNDO_SELL';item:number;undone:boolean;matched:boolean}

export function purchases(trades:Trade[]) {
  return trades.filter(t=>t.kind==='BUY' && !t.undone)
}

// Combat times are truncated to seconds. Same-second purchases cannot be placed reliably.
export function beforeEvent(trades:Trade[],seconds:number) {
  return purchases(trades).filter(t=>t.ms<seconds*1000).slice(-3)
}

export function milestones(trades:Trade[],items:Record<string,{gold?:{total:number}}>) {
  const seen=new Set<number>()
  return purchases(trades).filter(t=>{
    if (seen.has(t.item) || (items[t.item]?.gold?.total ?? 0)<2000) return false
    seen.add(t.item)
    return true
  })
}
