package com.grabmyseat.booking.booking;

import com.grabmyseat.booking.capacity.CapacityGate;
import com.grabmyseat.booking.room.PermitService;
import com.grabmyseat.booking.seat.SeatHolder;
import com.grabmyseat.booking.seat.SeatTakenException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class BookingService {

    public record BookingRequest(long eventId, List<Long> seatIds, UUID requestId) {}

    // what the buyer sees: seat labels like C5, never internal ids or saga states
    public record BookingView(UUID id, String status, String eventName, String venue, OffsetDateTime startsAt,
                              List<String> seats, long amountPaise, OffsetDateTime bookedAt) {}

    private final CapacityGate capacity;
    private final SeatHolder seatHolder;
    private final PermitService permits;
    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final boolean permitRequired;

    public BookingService(CapacityGate capacity, SeatHolder seatHolder, PermitService permits,
                          RedissonClient redisson, JdbcTemplate jdbc, NamedParameterJdbcTemplate named,
                          @Value("${grabmyseat.permit-required}") boolean permitRequired) {
        this.capacity = capacity;
        this.seatHolder = seatHolder;
        this.permits = permits;
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.named = named;
        this.permitRequired = permitRequired;
    }

    public UUID book(long userId, BookingRequest request, String permitToken) {
        List<Long> seatIds = request.seatIds();
        if (request.requestId() == null || seatIds == null || seatIds.isEmpty() || seatIds.size() > 4) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Pick between 1 and 4 seats.");
        }
        if (new HashSet<>(seatIds).size() != seatIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Each seat can be picked only once.");
        }
        UUID existing = findExisting(userId, request.requestId());
        if (existing != null) {
            return existing;
        }

        long eventId = request.eventId();
        String requestId = request.requestId().toString();
        String permitId = permitId(userId, request, permitToken);
        long amountPaise = priceOf(eventId, seatIds);

        long reserved;
        try {
            reserved = capacity.reserve(eventId, requestId, seatIds.size(), permitId);
        } catch (RedisException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Booking is unavailable right now. Try again soon.");
        }
        if (reserved == -1) {
            throw new ApiException(HttpStatus.CONFLICT, "Sold out.");
        }
        if (reserved == -2) {
            throw new ApiException(HttpStatus.CONFLICT, "Your turn was already used. Join the queue again.");
        }

        // sorted so two group bookings never wait on each other in opposite order
        RLock[] locks = seatIds.stream()
                .sorted()
                .map(id -> redisson.getLock("lock:seat:{" + eventId + "}:" + id))
                .toArray(RLock[]::new);
        RLock allSeats = redisson.getMultiLock(locks);

        boolean locked;
        try {
            locked = allSeats.tryLock(200, 10_000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            locked = false;
        }
        if (!locked) {
            capacity.release(eventId, requestId, permitId);
            throw new ApiException(HttpStatus.CONFLICT, "Those seats are being booked right now. Pick others.");
        }

        try {
            return seatHolder.holdSeats(eventId, seatIds, userId, request.requestId(), permitId, amountPaise);
        } catch (SeatTakenException e) {
            // a double tap waits on the lock, then finds its own seats HELD; releasing would undo the first tap
            UUID done = findExisting(userId, request.requestId());
            if (done != null) {
                return done;
            }
            capacity.release(eventId, requestId, permitId);
            throw e;
        } catch (DuplicateKeyException e) {
            return findExisting(userId, request.requestId());
        } finally {
            allSeats.unlock();
        }
    }

    public BookingView find(UUID id, long userId) {
        List<BookingView> rows = mine(userId, id);
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Booking not found.");
        }
        return rows.get(0);
    }

    public List<BookingView> mine(long userId) {
        return mine(userId, null);
    }

    // a cancelled booking has its seats freed, so it comes back with an empty seat list
    private List<BookingView> mine(long userId, UUID onlyId) {
        return jdbc.query("""
                SELECT b.id, b.status, e.name, e.venue, e.starts_at, b.amount_paise, b.created_at,
                       coalesce(string_agg(s.row_label || s.number, ',' ORDER BY s.id), '')
                FROM bookings b
                JOIN events e ON e.id = b.event_id
                LEFT JOIN seats s ON s.booking_id = b.id
                WHERE b.user_id = ? AND (?::uuid IS NULL OR b.id = ?::uuid)
                GROUP BY b.id, e.id
                ORDER BY b.created_at DESC
                """, (rs, n) -> new BookingView(
                        rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, OffsetDateTime.class),
                        rs.getString(8).isEmpty() ? List.of() : List.of(rs.getString(8).split(",")),
                        rs.getLong(6), rs.getObject(7, OffsetDateTime.class)),
                userId, onlyId, onlyId);
    }

    // price comes from the seats themselves, never from the client
    private long priceOf(long eventId, List<Long> seatIds) {
        var row = named.queryForMap("""
                SELECT count(*) AS n, coalesce(sum(price_paise), 0) AS total
                FROM seats WHERE event_id = :event AND id IN (:ids)
                """, Map.of("event", eventId, "ids", seatIds));
        if (((Number) row.get("n")).intValue() != seatIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Some of those seats are not part of this show.");
        }
        return ((Number) row.get("total")).longValue();
    }

    private String permitId(long userId, BookingRequest request, String token) {
        if (!permitRequired) {
            return "nopermit:" + request.requestId();
        }
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Join the queue first.");
        }
        try {
            return permits.verify(token, userId, request.eventId()).permitId();
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Your turn has ended. Join the queue again.");
        }
    }

    private UUID findExisting(long userId, UUID requestId) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM bookings WHERE user_id = ? AND request_id = ?",
                UUID.class, userId, requestId);
        return ids.isEmpty() ? null : ids.get(0);
    }
}
