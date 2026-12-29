import test from 'node:test'
import assert from 'node:assert/strict'
import {differences,impact,versionPair} from '../server/src/main/resources/static/patch.js'

const hero=(version,hp)=>({type:'champion',version,data:{Gnar:{stats:{hp},name:version}}})
const item=(version,total)=>({type:'item',version,data:{1055:{stats:{},gold:{total}}}})
const compare=(a,b)=>differences(a,b,a.type,'16.9.1','16.10.1')
test('按数字比较版本，拒绝错版、逆序、空文件和不完整数值',()=>{
  assert.ok(versionPair('16.9.1','16.10.1'))
  for(const bad of ['16.9.1','16.9','../16.11.1','16.8.1'])assert.ok(!versionPair('16.9.1',bad))
  for(const bad of [hero('16.10.1','10'),hero('16.11.1',1),item('16.10.1',1),{...hero('16.10.1',1),data:{}}])
    assert.throws(()=>compare(hero('16.9.1',1),bad))
})
test('名称变化不触发，缺失属性和零分开，保留新增及移除对象',()=>{
  const a=hero('16.9.1',20),b=hero('16.10.1',20)
  assert.deepEqual(compare(a,b),[])
  a.data.Gnar.stats.mp=0
  a.data.A={stats:{hp:1}}
  b.data.B={stats:{hp:2}}
  assert.deepEqual(compare(a,b).map(c=>c.lines[0]),['法力或能量 (mp) 0 → 缺失','仅旧快照有记录','仅新快照有记录'])
})
test('英雄、禁用、反选、对线和出装按结构化 ID 定位，同页去重',()=>{
  const c={heroes:[{id:'Gnar',picks:[],bans:[]},{id:'Vi',bans:[{target:'Gnar'}],picks:[{ours:'Gnar'}],
    build:{items:[1055,1055]}}],matches:[{ally:'Vi',enemy:'Gnar'}]}
  const result=impact(c,[...compare(hero('16.9.1',10),hero('16.10.1',9)),...compare(item('16.9.1',50),item('16.10.1',60))])
  assert.deepEqual(result.map(r=>[r.hero,r.entries.length]),[['Vi',4],['Gnar',1]])
  assert.deepEqual(result[0].entries[0].change.lines,['总价 50 → 60'])
})
