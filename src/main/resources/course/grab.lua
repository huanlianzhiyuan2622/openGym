-- Redis 6.2 中 TIME 后写入需要复制执行结果。
redis.replicate_commands()
local info, stock, users, stream, result = unpack(KEYS)
local course, user, ticket = unpack(ARGV)
local clock = redis.call('TIME')
local now = clock[1] * 1000 + math.floor(clock[2] / 1000)
local meta = redis.call('HMGET', info, 'opens', 'starts', 'version', 'closed', 'expires')
local left = tonumber(redis.call('GET', stock))
if not left or not meta[1] or redis.call('HEXISTS', users, '_') == 0 then
    return 'UNAVAILABLE'
end
if meta[4] == '1' then return 'CANCELLED' end
if now < tonumber(meta[1]) then return 'EARLY' end
if now >= tonumber(meta[2]) then return 'CLOSED' end
local existing = redis.call('HGET', users, user)
if existing then return existing end
if left <= 0 then return 'FULL' end

-- Lua 运行时错误不会自动回滚。先写队列，避免队列类型错误时扣掉库存。
local mid = redis.call('XADD', stream, '*', 'course', course, 'user', user,
    'ticket', ticket, 'version', meta[3], 'time', tostring(now))
redis.call('DECR', stock)
redis.call('HSET', users, user, ticket .. ':' .. mid)
redis.call('SET', result, user .. ':' .. course .. ':PENDING')
redis.call('PEXPIREAT', result, meta[5])
return ticket .. ':' .. mid
