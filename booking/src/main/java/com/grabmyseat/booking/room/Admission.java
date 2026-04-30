package com.grabmyseat.booking.room;

import java.util.List;
import java.util.UUID;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Admission {

    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;

    public Admission(RedissonClient redisson, JdbcTemplate jdbc) {
        this.redisson = redisson;
        this.jdbc = jdbc;
    }

    public int join(long eventId, long userId) {
        RScoredSortedSet<String> room = room(eventId);
        room.addIfAbsent(System.currentTimeMillis(), String.valueOf(userId));
        return room.rank(String.valueOf(userId)) + 1;
    }

    public Integer position(long eventId, long userId) {
        Integer rank = room(eventId).rank(String.valueOf(userId));
        return rank == null ? null : rank + 1;
    }

    @Scheduled(fixedRate = 5_000)
    public void tick() {
        for (long eventId : jdbc.queryForList("SELECT id FROM events", Long.class)) {
            for (String userId : room(eventId).pollFirst(100)) {
                String permit = UUID.randomUUID().toString();
                redisson.getBucket(permitKey(eventId, Long.parseLong(userId)), StringCodec.INSTANCE).set(permit);
                redisson.getSet("permits:{" + eventId + "}", StringCodec.INSTANCE).add(permit);
            }
        }
    }

    public boolean valid(long eventId, String permit) {
        return redisson.getSet("permits:{" + eventId + "}", StringCodec.INSTANCE).contains(permit);
    }

    public String storedPermit(long eventId, long userId) {
        return (String) redisson.getBucket(permitKey(eventId, userId), StringCodec.INSTANCE).get();
    }

    private RScoredSortedSet<String> room(long eventId) {
        return redisson.getScoredSortedSet("wr:{" + eventId + "}", StringCodec.INSTANCE);
    }

    private static String permitKey(long eventId, long userId) {
        return "permit:{" + eventId + "}:" + userId;
    }
}
