local users, stock, result, stream = unpack(KEYS)
local user, course, ticket, state, group, mid = unpack(ARGV)
local current = redis.call('HGET', users, user)
-- 旧消息重试或重复退课时，不能释放新一轮抢到的名额。
if current and string.sub(current, 1, 36) == ticket then
    if state == 'CONFIRMED' then
        redis.call('HSET', users, user, ticket)
    else
        redis.call('HDEL', users, user)
        if redis.call('EXISTS', stock) == 1 then redis.call('INCR', stock) end
    end
end
redis.call('SET', result, user .. ':' .. course .. ':' .. state, 'EX', 86400)
if mid ~= '' then
    redis.call('XACK', stream, group, mid)
    redis.call('XDEL', stream, mid)
end
return 1
