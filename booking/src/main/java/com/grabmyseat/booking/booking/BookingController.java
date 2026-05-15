package com.grabmyseat.booking.booking;

import com.grabmyseat.booking.booking.BookingService.BookingRequest;
import com.grabmyseat.booking.booking.BookingService.BookingView;
import com.grabmyseat.booking.user.UserService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookings;
    private final UserService users;

    public BookingController(BookingService bookings, UserService users) {
        this.bookings = bookings;
        this.users = users;
    }

    @PostMapping
    public ResponseEntity<Map<String, UUID>> book(@RequestBody BookingRequest request,
                                                  @RequestHeader(value = "X-Permit", required = false) String permit,
                                                  Principal principal) {
        UUID bookingId = bookings.book(users.idOf(principal), request, permit);
        return ResponseEntity.accepted().body(Map.of("bookingId", bookingId));
    }

    @GetMapping
    public List<BookingView> mine(Principal principal) {
        return bookings.mine(users.idOf(principal));
    }

    @GetMapping("/{id}")
    public BookingView get(@PathVariable UUID id, Principal principal) {
        return bookings.find(id, users.idOf(principal));
    }
}
