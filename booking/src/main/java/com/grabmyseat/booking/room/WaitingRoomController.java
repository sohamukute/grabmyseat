package com.grabmyseat.booking.room;

import com.grabmyseat.booking.user.UserService;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events/{eventId}/waiting-room")
public class WaitingRoomController {

    private final Admission admission;
    private final UserService users;

    public WaitingRoomController(Admission admission, UserService users) {
        this.admission = admission;
        this.users = users;
    }

    @PostMapping("/join")
    public Map<String, Object> join(@PathVariable long eventId, Principal principal) {
        long userId = users.idOf(principal);
        String permit = admission.storedPermit(eventId, userId);
        if (permit != null) return Map.of("position", 0, "permit", permit);
        return Map.of("position", admission.join(eventId, userId));
    }

    @GetMapping("/position")
    public Map<String, Object> position(@PathVariable long eventId, Principal principal) {
        long userId = users.idOf(principal);
        String permit = admission.storedPermit(eventId, userId);
        if (permit != null) return Map.of("position", 0, "permit", permit);
        Integer position = admission.position(eventId, userId);
        return Map.of("position", position == null ? 0 : position);
    }

    @GetMapping("/permit")
    public ResponseEntity<Map<String, String>> permit(@PathVariable long eventId, Principal principal) {
        String permit = admission.storedPermit(eventId, users.idOf(principal));
        if (permit == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("permit", permit));
    }
}
