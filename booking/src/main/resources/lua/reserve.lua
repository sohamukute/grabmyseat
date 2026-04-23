-- KEYS[1] cap:{E}  ARGV[1] qty
-- returns qty, or -1 when sold out
local left = tonumber(redis.call('GET', KEYS[1]) or '0')
local qty = tonumber(ARGV[1])
if left < qty then return -1 end
redis.call('DECRBY', KEYS[1], qty)
return qty
