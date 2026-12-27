export type Context = { ally?: string | null; enemy?: string | null; jungle?: string | null }
type Evidence = { id:string; title:string; text:string }
type Part = { text:string; sources:Evidence[] }

export function cloudTurn(context:Context, parts:Part[]) {
  const ids=new Set<string>()
  for (const part of parts) {
    const originals=part.sources.map(s=>s.title+'\n'+s.text)
    const all=part.text===originals.join('\n\n')
    for (const [i,source] of part.sources.entries()) {
      if (all || part.text===originals[i]) ids.add(source.id)
      if (ids.size===4) break
    }
    if (ids.size===4) break
  }
  return { context:{...context}, ids:[...ids] }
}
