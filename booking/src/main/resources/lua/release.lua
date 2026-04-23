-- KEYS[1] cap:{E}  ARGV[1] qty
return redis.call('INCRBY', KEYS[1], ARGV[1])
