local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_rate = tonumber(ARGV[2])
local now = tonumber(ARGV[3])

local bucket = redis.call('HMGET', key, 'tokens', 'last_refill')
local tokens = tonumber(bucket[1])
local last_refill = tonumber(bucket[2])

if not tokens then
    tokens = capacity
    last_refill = now
else
    local elapsed = math.max(0, now - last_refill)
    local refill = math.floor(elapsed * refill_rate)
    tokens = math.min(capacity, tokens + refill)
    if refill > 0 then
        last_refill = now
    end
end

if tokens > 0 then
    redis.call('HMSET', key, 'tokens', tokens - 1, 'last_refill', last_refill)
    redis.call('EXPIRE', key, 60)
    return 1
else
    return 0
end
