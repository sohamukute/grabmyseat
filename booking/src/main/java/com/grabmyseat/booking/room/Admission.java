package com.grabmyseat.booking.room;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Admission {

    private static final Duration PERMIT_TTL = Duration.ofMinutes(10);

    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final CapacityGate capacity;
    private final PermitService permits;
    private final Connections connections;
    private final Set<Long> soldOutSent = ConcurrentHashMap.newKeySet();

    public Admission(RedissonClient redisson, JdbcTemplate jdbc, CapacityGate capacity,
                     PermitService permits, Connections connections) {
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.capacity = capacity;
        this.permits = permits;
        this.connections = connections;
    }

    // events created after startup are not subscribed until restart, switch to a pattern topic if events get added live
    @EventListener(ApplicationReadyEvent.class)
    public void subscribe() {
        for (long eventId : eventIds()) {
            topic(eventId).addListener(String.class, (channel, msg) -> deliver(eventId, msg));
        }
    }

    @Scheduled(fixedRate = 5_000)
    public void tick() {
        for (long eventId : eventIds()) {
            admit(eventId);
            pushPositions(eventId);
        }
    }

    private void admit(long eventId) {
        RLock lock = redisson.getLock("admission:{" + eventId + "}");
        try {
            // never unlocked on purpose: the 4.9 s lease is the admission window, so across all
            // instances only one batch goes out per tick
            if (!lock.tryLock(0, 4_900, TimeUnit.MILLISECONDS)) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        long left = capacity.remaining(eventId);
        if (left <= 0) {
            if (soldOutSent.add(eventId)) topic(eventId).publish("0|sold_out|");
            return;
        }
        soldOutSent.remove(eventId);
        int batch = (int) Math.min(100, left * 2);
        for (String userId : room(eventId).pollFirst(batch)) {
            long id = Long.parseLong(userId);
            String permit = permits.issue(id, eventId, PERMIT_TTL);
            redisson.getBucket(permitKey(eventId, id), StringCodec.INSTANCE).set(permit, PERMIT_TTL);
            topic(eventId).publish(id + "|admitted|" + permit);
        }
    }

    // one ZRANK per connected user per tick, O(connected) per instance. Past a few thousand waiting,
    // push rank at join minus an admitted:{eventId} counter instead
    private void pushPositions(long eventId) {
        RScoredSortedSet<String> room = room(eventId);
        for (long userId : connections.users(eventId)) {
            Integer rank = room.rank(String.valueOf(userId));
            if (rank != null) connections.send(eventId, userId, "position", String.valueOf(rank + 1));
        }
    }

    // message = userId|type|permit
    private void deliver(long eventId, String msg) {
        String[] f = msg.split("\\|", -1);
        if (f[1].equals("admitted")) {
            connections.send(eventId, Long.parseLong(f[0]), "admitted", f[2]);
        } else if (f[1].equals("sold_out")) {
            for (long userId : connections.users(eventId)) {
                connections.send(eventId, userId, "sold_out", "sold out");
            }
        }
    }

    public String storedPermit(long eventId, long userId) {
        return (String) redisson.getBucket(permitKey(eventId, userId), StringCodec.INSTANCE).get();
    }

    public Integer position(long eventId, long userId) {
        Integer rank = room(eventId).rank(String.valueOf(userId));
        return rank == null ? null : rank + 1;
    }

    private List<Long> eventIds() {
        return jdbc.queryForList("SELECT id FROM events", Long.class);
    }

    private RScoredSortedSet<String> room(long eventId) {
        return redisson.getScoredSortedSet("wr:{" + eventId + "}", StringCodec.INSTANCE);
    }

    private RTopic topic(long eventId) {
        return redisson.getTopic("wr-events:{" + eventId + "}", StringCodec.INSTANCE);
    }

    private static String permitKey(long eventId, long userId) {
        return "permit:{" + eventId + "}:" + userId;
    }
}
