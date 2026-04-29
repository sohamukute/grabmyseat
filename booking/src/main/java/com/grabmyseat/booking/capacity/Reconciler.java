package com.grabmyseat.booking.capacity;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Reconciler {

    private final CapacityGate capacity;
    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public Reconciler(CapacityGate capacity, RedissonClient redisson, JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.capacity = capacity;
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.named = named;
    }

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        for (Long eventId : jdbc.queryForList("SELECT id FROM events", Long.class)) {
            reconcile(eventId);
        }
    }

    private void reconcile(long eventId) {
        // read Redis first: a booking that commits between our reads can only make cap too high, never too low
        Map<String, String> resv = redisson.<String, String>getMap("resv:{" + eventId + "}", StringCodec.INSTANCE).readAllMap();
        long available = jdbc.queryForObject(
                "SELECT count(*) FROM seats WHERE event_id = ? AND status = 'AVAILABLE'", Long.class, eventId);

        Set<String> booked = new HashSet<>();
        if (!resv.isEmpty()) {
            List<UUID> ids = resv.keySet().stream().map(UUID::fromString).toList();
            booked.addAll(named.queryForList(
                    "SELECT request_id::text FROM bookings WHERE event_id = :event AND request_id IN (:ids)",
                    Map.of("event", eventId, "ids", ids), String.class));
        }

        // reservations with no booking row yet are in flight: their seats are still AVAILABLE but already taken from cap
        long inFlight = 0;
        for (Map.Entry<String, String> e : resv.entrySet()) {
            if (!booked.contains(e.getKey())) {
                inFlight += Long.parseLong(e.getValue());
            }
        }

        long expected = Math.max(0, available - inFlight);
        if (expected != capacity.remaining(eventId)) {
            capacity.reset(eventId, expected);
        }
    }
}
