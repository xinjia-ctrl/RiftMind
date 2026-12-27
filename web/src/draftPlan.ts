export function inferJungler(opponents:string[],roles:(id:string)=>string) {
  const possible=opponents.filter(id=>roles(id).includes('2'))
  return possible.length===1 ? possible[0] : ''
}

export function draftPayload(ally:string,enemy:string,lane:number,allies:string[],opponents:string[],
  chosen:string|undefined,roles:(id:string)=>string) {
  const jungler=chosen===undefined ? inferJungler(opponents,roles) : chosen
  return {ally,enemy,lane,allies:[...allies],opponents:[...opponents],jungler,inferred:!!jungler && chosen===undefined}
}
