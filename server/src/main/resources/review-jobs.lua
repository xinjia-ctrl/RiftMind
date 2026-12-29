-- Standalone Redis. One atomic transition on the shared queue and its bounded receipts.
redis.replicate_commands()
local p = KEYS[1]
local op, id, token, input, extra = unpack(ARGV)
local queue, slots, capacity = p..'queue', p..'receipts', p..'capacity'
local limit = tonumber(ARGV[6])
local RETENTION = 86400000 -- Keep receipts for 24 hours after submission.
local t = redis.call('TIME')
local now = t[1]*1000 + math.floor(t[2]/1000)
local function key(i) return p..'task:'..i end
local function state(i) return redis.call('HGET',key(i),'state') end
-- Running tasks from the single-consumer version use the original namespace lease.
local function lease(i)
  if redis.call('HGET',key(i),'parallel') then return p..'lease:'..i end
  return p..'lease'
end
local transitions = {
  queued = {running=true, cancelled=true, timeout=true},
  running = {running=true, done=true, failed=true, cancelled=true, timeout=true}
}
local function append(i, nextState, event)
  local k = key(i)
  local current = state(i)
  if not current or not transitions[current] or not transitions[current][nextState] then return false end
  local n = redis.call('HINCRBY',k,'n',1)
  redis.call('HSET',k,'state',nextState,tostring(n),event)
  if nextState ~= 'running' then
    redis.call('LREM',queue,0,i)
    local lock=lease(i)
    if current=='running' and redis.call('GET',lock)==redis.call('HGET',k,'owner') then redis.call('DEL',lock) end
    if redis.call('LLEN',queue)==0 then redis.call('DEL',capacity) end
  end
  return true
end
local function stop(i,s,message)
  return append(i,s,cjson.encode({type='error',data=message}))
end
-- The lease is never handed to a second worker for the same running job.
local running, head = 0, nil
for _,i in ipairs(redis.call('LRANGE',queue,0,-1)) do
  local s = state(i)
  if not s then redis.call('LREM',queue,0,i)
  elseif tonumber(redis.call('HGET',key(i),'deadline')) <= now then
    stop(i,'timeout','复盘超时，已停止后续步骤。已发出的请求仍可能计费。')
  elseif s=='running' and redis.call('GET',lease(i))~=redis.call('HGET',key(i),'owner') then
    stop(i,'failed','执行节点失联，保留已有结果，未重发模型请求。')
  elseif s=='running' then running=running+1
  elseif s=='queued' and not head then head=i
  end
end
-- The first submission fixes the limit until the queue drains. Existing queues default to one.
local compatible=redis.call('LLEN',queue)==0 or tonumber(redis.call('GET',capacity) or '1')==limit
if op=='claim' then
  if not compatible or not head or running>=limit then return {} end
  if limit>1 then redis.call('HSET',key(head),'parallel','1') end
  if not redis.call('SET',lease(head),token,'PX',input,'NX') then return {} end
  redis.call('HSET',key(head),'owner',token,'state','running')
  return {head,redis.call('HGET',key(head),'query')}
end
local k=key(id)
local s=state(id)
if op=='renew' or op=='emit' then
  local lock=lease(id)
  if s~='running' or redis.call('GET',lock)~=token or redis.call('HGET',k,'owner')~=token then return {} end
  if op=='renew' then
    -- Poll cancellation frequently, but only extend after 30% of the lease has elapsed.
    if redis.call('PTTL',lock) <= tonumber(input)*0.7 then
      redis.call('PEXPIRE',lock,input)
      return {'extended'}
    end
  elseif not append(id,extra,input) then return {} end
  return {'ok'}
end
if op=='submit' then
  if s then
    if redis.call('HGET',k,'query')~=input then return {'409'} end
  else
    if not compatible then return {'503'} end
    redis.call('ZREMRANGEBYSCORE',slots,'-inf',now)
    if redis.call('LLEN',queue)>=limit+3 or redis.call('ZCARD',slots)>=100 then return {'429'} end
    redis.call('HSET',k,'state','queued','query',input,'deadline',now+tonumber(extra),'n',0)
    redis.call('PEXPIRE',k,RETENTION)
    redis.call('ZADD',slots,now+600000,id)
    redis.call('PEXPIRE',slots,600000)
    redis.call('SET',capacity,limit,'PX',RETENTION)
    redis.call('RPUSH',queue,id)
    redis.call('PEXPIRE',queue,RETENTION)
    redis.call('PEXPIRE',p..'snapshot:'..token,600000)
  end
elseif not s then return {'404'} end
local after=0
if op~='submit' then after=tonumber(input) end
if after<0 or after>tonumber(redis.call('HGET',k,'n')) then return {'400'} end
if op=='cancel' and (s=='queued' or s=='running') then
  stop(id,'cancelled','任务已取消，已发出的请求仍可能计费。')
end
local n=redis.call('HGET',k,'n')
local result={'200',state(id),n}
for i=after+1,tonumber(n) do table.insert(result,redis.call('HGET',k,tostring(i))) end
return result
