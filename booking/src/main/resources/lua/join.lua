-- KEYS[1] wr:{E}  ARGV[1] userId
-- score is the join time in microseconds from Redis's own clock, so every instance agrees on the order
-- NX keeps the first score when a user joins again
-- returns the 0 based position
local t = redis.call('TIME')
local score = tonumber(t[1]) * 1000000 + tonumber(t[2])
redis.call('ZADD', KEYS[1], 'NX', score, ARGV[1])
return redis.call('ZRANK', KEYS[1], ARGV[1])
