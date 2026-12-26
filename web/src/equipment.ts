import {cdn,request} from './data'
export type Items=Record<string,{name:string;gold?:{total:number}}>
const cache=new Map<string,Promise<Items>>()
export function equipment(patch:string) {
  let pending=cache.get(patch)
  if (!pending) {
    pending=request<{data:Items}>(cdn+patch+'/data/zh_CN/item.json')
      .then(r=>r.data).catch(()=>{cache.delete(patch);return {}})
    cache.set(patch,pending)
  }
  return pending
}
