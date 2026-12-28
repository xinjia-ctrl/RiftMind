import {sampleFor,type Game} from './focus'
import type {Report,Sample} from './timeline'

export const championId = (raw:string) => raw === 'FiddleSticks' ? 'Fiddlesticks' : raw
type Target={add:(sample:Sample,importing:boolean)=>Promise<{saved:boolean;message:string}>}

export function createHistoryImport(current:()=>Target|undefined,label:(game:Game)=>string){
  async function importRow(row:Sample|undefined,log:(text:string)=>void){
    const target=current()
    if(!target) return false
    if(!row){log('时间线与结算不一致');return false}
    const result=await target.add(row,true)
    if(target!==current())return false
    log(result.message)
    return result.saved
  }
  async function saveReports(reports:{game:Game;timeline:Report}[],log:(text:string)=>void){
    let saved=0
    const target=current()
    if(!target)return
    for(const {game,timeline} of reports){
      if(target!==current())return
      const row=sampleFor({...game,champion:championId(game.champion)},timeline)
      if(await importRow(row,message=>log(label(game)+message))) saved++
    }
    if(target!==current())return
    return saved
  }
  return {importRow,saveReports}
}
