package com.grabmyseat.booking.booking;

import com.grabmyseat.booking.capacity.CapacityGate;
import com.grabmyseat.booking.room.PermitService;
import com.grabmyseat.booking.seat.SeatHolder;
import com.grabmyseat.booking.seat.SeatTakenException;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class BookingService {

    public record BookingRequest(long eventId, List<Long> seatIds, UUID requestId) {}

    public record BookingView(UUID id, String status, int seatCount, List<Long> seatIds) {}

    private final CapacityGate capacity;
    private final SeatHolder seatHolder;
    private final PermitService permits;
    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final boolean permitRequired;

    public BookingService(CapacityGate capacity, SeatHolder seatHolder, PermitService permits,
                          RedissonClient redisson, JdbcTemplate jdbc,
                          @Value("${grabmyseat.permit-required}") boolean permitRequired) {
        this.capacity = capacity;
        this.seatHolder = seatHolder;
        this.permits = permits;
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.permitRequired = permitRequired;
    }

    public UUID book(long userId, BookingRequest request, String permit) {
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
        checkPermit(userId, eventId, permit);
        String requestId = request.requestId().toString();
        if (capacity.reserve(eventId, requestId, seatIds.size()) == -1) {
            throw new ApiException(HttpStatus.CONFLICT, "Sold out.");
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
            capacity.release(eventId, requestId);
            throw new ApiException(HttpStatus.CONFLICT, "Those seats are being booked right now. Pick others.");
        }

        try {
            return seatHolder.holdSeats(eventId, seatIds, userId, request.requestId());
        } catch (SeatTakenException e) {
            // a double tap waits on the lock, then finds its own seats HELD; releasing would undo the first tap
            UUID done = findExisting(userId, request.requestId());
            if (done != null) {
                return done;
            }
            capacity.release(eventId, requestId);
            throw e;
        } catch (DuplicateKeyException e) {
            return findExisting(userId, request.requestId());
        } finally {
            allSeats.unlock();
        }
    }

    public BookingView find(UUID id, long userId) {
        List<BookingView> rows = jdbc.query("SELECT status, seat_count FROM bookings WHERE id = ? AND user_id = ?",
                (rs, n) -> new BookingView(id, rs.getString(1), rs.getInt(2), null), id, userId);
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Booking not found.");
        }
        List<Long> seatIds = jdbc.queryForList("SELECT id FROM seats WHERE booking_id = ? ORDER BY id", Long.class, id);
        return new BookingView(id, rows.get(0).status(), rows.get(0).seatCount(), seatIds);
    }

    private void checkPermit(long userId, long eventId, String permit) {
        if (!permitRequired) {
            return;
        }
        if (permit == null || permit.isBlank()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "A permit from the waiting room is required.");
        }
        try {
            permits.verify(permit, userId, eventId);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Invalid permit.");
        }
    }

    private UUID findExisting(long userId, UUID requestId) {
        List<UUID> ids = jdbc.queryForList("SELECT id FROM bookings WHERE user_id = ? AND request_id = ?",
                UUID.class, userId, requestId);
        return ids.isEmpty() ? null : ids.get(0);
    }
}
