-- KEYS[1] cap:{E}  KEYS[2] resv:{E}
-- ARGV[1] requestId  ARGV[2] qty
-- returns qty, or -1 when sold out
local done = redis.call('HGET', KEYS[2], ARGV[1])
if done then return tonumber(done) end
local left = tonumber(redis.call('GET', KEYS[1]) or '0')
local qty = tonumber(ARGV[2])
if left < qty then return -1 end
redis.call('DECRBY', KEYS[1], qty)
redis.call('HSET', KEYS[2], ARGV[1], qty)
return qty
