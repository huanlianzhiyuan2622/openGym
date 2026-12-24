-- 调用方持有场次行锁。把数据库有效预约与尚未落库的消息按用户合并。
redis.replicate_commands()
local info, stock, users, stream = unpack(KEYS)
local course, capacity, opens, starts, version, closed, expires = unpack(ARGV)
local seats, withdrawn = {}, {}
for i = 8, #ARGV, 3 do
    local user, ticket, status = ARGV[i], ARGV[i+1], ARGV[i+2]
    if status == 'CONFIRMED' then seats[user] = ticket else withdrawn[user] = ticket end
end

local function include(entry)
    local data = {}
    for i = 1, #entry[2], 2 do data[entry[2][i]] = entry[2][i+1] end
    if data.course == course and data.version == version and not seats[data.user]
        and withdrawn[data.user] ~= data.ticket then
        seats[data.user] = data.ticket .. ':' .. entry[1]
        local result = 'course:result:' .. data.ticket
        redis.call('SET', result, data.user .. ':' .. course .. ':PENDING')
        redis.call('PEXPIREAT', result, expires)
    end
end

if closed == '0' then
    if redis.call('HEXISTS', users, '_') == 0 then
        -- 整个占位表丢失时才扫描专用流。已完成消息会在确认时删除。
        for _, entry in ipairs(redis.call('XREVRANGE', stream, '+', '-')) do include(entry) end
    else
        for _, value in ipairs(redis.call('HVALS', users)) do
            if #value > 36 then
                local mid = string.sub(value, 38)
                local entry = redis.call('XRANGE', stream, mid, mid)[1]
                if entry then include(entry) end
            end
        end
    end
end

redis.call('HSET', info, 'opens', opens, 'starts', starts, 'version', version,
    'closed', closed, 'expires', expires)
redis.call('DEL', users)
redis.call('HSET', users, '_', version)
local count = 0
for user, value in pairs(seats) do
    redis.call('HSET', users, user, value)
    count = count + 1
end
redis.call('SET', stock, math.max(0, tonumber(capacity) - count))
for _, key in ipairs({stock, users}) do redis.call('PEXPIREAT', key, expires) end
-- 定时核对持续失败时关闭入口，保留占位和未完成消息供恢复。
redis.call('PEXPIRE', info, 90000)
return count
