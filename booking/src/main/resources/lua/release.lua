-- same keys as reserve.lua, ARGV[1] requestId  ARGV[2] permitId
-- safe to call twice
local qty = redis.call('HGET', KEYS[2], ARGV[1])
if not qty then return 0 end
redis.call('HDEL', KEYS[2], ARGV[1])
redis.call('HDEL', KEYS[3], ARGV[2])
redis.call('INCRBY', KEYS[1], qty)
return tonumber(qty)
