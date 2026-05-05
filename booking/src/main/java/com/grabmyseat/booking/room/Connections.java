package com.grabmyseat.booking.room;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class Connections {

    record Key(long eventId, long userId) {}

    private final Map<Key, SseEmitter> emitters = new ConcurrentHashMap<>();

    public void add(long eventId, long userId, SseEmitter emitter) {
        Key key = new Key(eventId, userId);
        emitters.put(key, emitter);
        // remove(key, emitter) so an old tab closing does not drop the new tab's emitter
        emitter.onCompletion(() -> emitters.remove(key, emitter));
        emitter.onTimeout(() -> emitters.remove(key, emitter));
        emitter.onError(e -> emitters.remove(key, emitter));
    }

    public void send(long eventId, long userId, String name, String data) {
        Key key = new Key(eventId, userId);
        SseEmitter emitter = emitters.get(key);
        if (emitter == null) return;
        try {
            emitter.send(SseEmitter.event().name(name).data(data));
        } catch (IOException | IllegalStateException e) {
            emitters.remove(key, emitter);
        }
    }

    public List<Long> users(long eventId) {
        return emitters.keySet().stream().filter(k -> k.eventId() == eventId).map(Key::userId).toList();
    }

    @Scheduled(fixedRate = 20_000)
    public void keepAlive() {
        emitters.forEach((key, emitter) -> {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(key, emitter);
            }
        });
    }
}
