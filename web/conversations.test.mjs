import 'fake-indexeddb/auto'
import test from 'node:test'
import assert from 'node:assert/strict'
import {saveConversation,listConversations,matchNumber,removeConversation} from './src/conversations.ts'
const game={mapId:11,id:'JP1_9',champion:'Gnar',player:2}
const turns=Array.from({length:8},(_,i)=>({question:'问题'+i,anchor:{topic:'小龙',ordinal:2},facts:['13:30'],choices:[]}))
test('显式保存六轮，重新打开保留事件指代，匹配场次重排和不同玩家',async()=>{
  const row=await saveConversation(' A#JP ',game,turns)
  const [loaded]=await listConversations('a#jp')
  assert.deepEqual(loaded.turns,turns.slice(-6))
  assert.deepEqual(loaded.turns.at(-1).anchor,{topic:'小龙',ordinal:2})
  assert.equal(matchNumber(loaded,'a#JP',[{...game,id:'JP1_3'},game]),2)
  assert.equal(matchNumber(loaded,'other#JP',[game]),0)
  assert.equal(matchNumber(loaded,'a#JP',[{...game,player:3}]),0)
  assert.equal(matchNumber(loaded,'a#JP',[]),0)
  assert.deepEqual(await listConversations('other#JP'),[])
  await removeConversation('other#JP',row.id)
  assert.equal((await listConversations('a#JP')).length,1)
  await removeConversation('a#JP',row.id)
  assert.deepEqual(await listConversations('a#JP'),[])
})
test('拒绝无效场次与空会话，相同对局可分别保存多个版本',async()=>{
  await assert.rejects(saveConversation('a',game,[]))
  await assert.rejects(saveConversation('a',{...game,player:0},turns))
  await assert.rejects(saveConversation('a',{...game,mapId:12},turns))
  await Promise.all([saveConversation('b',game,turns),saveConversation('b',game,turns.slice(-1))])
  assert.equal((await listConversations('b')).length,2)
})
