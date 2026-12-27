import test from 'node:test'
import assert from 'node:assert/strict'
import {cloudTurn} from './src/coachContext.ts'

const sources=['开局','六级'].map(id=>({id,title:'纳尔打卡蜜尔',text:id+'建议'}))
const part={text:'纳尔打卡蜜尔\n六级建议',sources}

test('选中非首条攻略时只提交实际显示的依据，忽略中断的片段并去重',()=>{
  const result=cloudTurn({},[part,part,{...part,text:'纳尔打卡蜜尔\n开局'}])
  assert.deepEqual(result.ids,['六级'])
})

test('换边后之前的回答仍保留原视角，不附带历史问题',()=>{
  const context={ally:'Gnar',enemy:'Camille',jungle:'LeeSin'}
  const prev=cloudTurn(context,[part])
  Object.assign(context,{ally:'Camille',enemy:'Gnar',jungle:null})
  assert.deepEqual(prev,{context:{ally:'Gnar',enemy:'Camille',jungle:'LeeSin'},ids:['六级']})
  assert.deepEqual(cloudTurn(context,[]).ids,[])
})

test('多条原文完整展示时带上对应依据，截断时不提交整组',()=>{
  const text=sources.map(s=>s.title+'\n'+s.text).join('\n\n')
  assert.deepEqual(cloudTurn({},[{text,sources}]).ids,['开局','六级'])
  assert.deepEqual(cloudTurn({},[{text:text.slice(0,-1),sources}]).ids,[])
})
