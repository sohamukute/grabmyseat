package com.grabmyseat.booking.room;

import com.grabmyseat.booking.user.UserService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/events/{eventId}/waiting-room")
public class WaitingRoomController {

    private final RScript script;
    private final String joinSha;
    private final Admission admission;
    private final Connections connections;
    private final UserService users;

    public WaitingRoomController(RedissonClient redisson, Admission admission, Connections connections, UserService users) {
        this.script = redisson.getScript(StringCodec.INSTANCE);
        this.joinSha = script.scriptLoad(read("lua/join.lua"));
        this.admission = admission;
        this.connections = connections;
        this.users = users;
    }

    @PostMapping("/join")
    public Map<String, Object> join(@PathVariable long eventId, Principal principal) {
        long userId = users.idOf(principal);
        String permit = admission.storedPermit(eventId, userId);
        if (permit != null) return Map.of("position", 0, "permit", permit);
        Long rank = script.evalSha(RScript.Mode.READ_WRITE, joinSha, RScript.ReturnType.INTEGER,
                List.of("wr:{" + eventId + "}"), String.valueOf(userId));
        return Map.of("position", rank + 1);
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@PathVariable long eventId, Principal principal) {
        long userId = users.idOf(principal);
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(30).toMillis());
        connections.add(eventId, userId, emitter);
        // admitted while disconnected? hand the permit over now
        String permit = admission.storedPermit(eventId, userId);
        if (permit != null) {
            connections.send(eventId, userId, "admitted", permit);
        } else {
            Integer position = admission.position(eventId, userId);
            if (position != null) connections.send(eventId, userId, "position", String.valueOf(position));
        }
        // nginx buffers responses by default, which would hold SSE events back
        return ResponseEntity.ok().header("X-Accel-Buffering", "no").body(emitter);
    }

    @GetMapping("/permit")
    public ResponseEntity<Map<String, String>> permit(@PathVariable long eventId, Principal principal) {
        String permit = admission.storedPermit(eventId, users.idOf(principal));
        if (permit == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("permit", permit));
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
