export type Context = { ally?: string | null; enemy?: string | null; jungle?: string | null }
type Evidence = { id:string; title:string; text:string }
type Part = { text:string; sources:Evidence[] }

export function cloudTurn(context:Context, parts:Part[]) {
  const ids=new Set<string>()
  for (const part of parts) {
    const selected=part.sources.find(s=>part.text===s.title+'\n'+s.text)
    if (selected) ids.add(selected.id)
    if (ids.size===4) break
  }
  return { context:{...context}, ids:[...ids] }
}
