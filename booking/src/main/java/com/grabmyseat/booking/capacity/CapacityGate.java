package com.grabmyseat.booking.capacity;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class CapacityGate {

    private final RedissonClient redisson;
    private final RScript script;
    private final String reserveSha;
    private final String releaseSha;

    public CapacityGate(RedissonClient redisson) {
        this.redisson = redisson;
        this.script = redisson.getScript(StringCodec.INSTANCE);
        this.reserveSha = script.scriptLoad(read("lua/reserve.lua"));
        this.releaseSha = script.scriptLoad(read("lua/release.lua"));
    }

    public long reserve(long eventId, String requestId, int qty, String permitId) {
        Long r = script.evalSha(RScript.Mode.READ_WRITE, reserveSha, RScript.ReturnType.INTEGER,
                keys(eventId), requestId, String.valueOf(qty), permitId);
        return r;
    }

    public void release(long eventId, String requestId, String permitId) {
        script.evalSha(RScript.Mode.READ_WRITE, releaseSha, RScript.ReturnType.INTEGER,
                keys(eventId), requestId, permitId);
    }

    public long remaining(long eventId) {
        String v = (String) redisson.getBucket("cap:{" + eventId + "}", StringCodec.INSTANCE).get();
        return v == null ? 0 : Long.parseLong(v);
    }

    public void init(long eventId, long seats) {
        redisson.getBucket("cap:{" + eventId + "}", StringCodec.INSTANCE).setIfAbsent(String.valueOf(seats));
    }

    public void reset(long eventId, long seats) {
        redisson.getBucket("cap:{" + eventId + "}", StringCodec.INSTANCE).set(String.valueOf(seats));
    }

    private static List<Object> keys(long eventId) {
        String tag = "{" + eventId + "}";
        return List.of("cap:" + tag, "resv:" + tag, "used:" + tag);
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
