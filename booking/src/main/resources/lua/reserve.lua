-- KEYS[1] cap:{E}  KEYS[2] resv:{E}  KEYS[3] used:{E}
-- ARGV[1] requestId  ARGV[2] qty  ARGV[3] permitId
-- returns qty, -1 sold out, -2 permit already used
local done = redis.call('HGET', KEYS[2], ARGV[1])
if done then return tonumber(done) end
if redis.call('HEXISTS', KEYS[3], ARGV[3]) == 1 then return -2 end
local left = tonumber(redis.call('GET', KEYS[1]) or '0')
local qty = tonumber(ARGV[2])
if left < qty then return -1 end
redis.call('DECRBY', KEYS[1], qty)
redis.call('HSET', KEYS[2], ARGV[1], qty)
redis.call('HSET', KEYS[3], ARGV[3], ARGV[1])
return qty
