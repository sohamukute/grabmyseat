package com.grabmyseat.booking.room;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class PermitService {

    public record Permit(long userId, long eventId, String permitId) {}

    private final byte[] secret;

    public PermitService(@Value("${grabmyseat.permit-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        if (this.secret.length < 32) {
            throw new IllegalStateException("grabmyseat.permit-secret must be at least 32 bytes");
        }
    }

    // token = base64url(userId|eventId|expiresAt|permitId) "." base64url(HMAC-SHA256(payload))
    public String issue(long userId, long eventId, Duration ttl) {
        long expiresAt = Instant.now().plus(ttl).getEpochSecond();
        String payload = userId + "|" + eventId + "|" + expiresAt + "|" + UUID.randomUUID();
        return b64(payload.getBytes(StandardCharsets.UTF_8)) + "." + b64(hmac(payload));
    }

    public Permit verify(String token, long loggedInUserId, long eventId) {
        if (token == null) throw new IllegalArgumentException("missing permit");
        String[] parts = token.split("\\.");
        if (parts.length != 2) throw new IllegalArgumentException("malformed permit");
        String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        byte[] given = Base64.getUrlDecoder().decode(parts[1]);
        // constant time compare, a normal equals leaks the signature byte by byte through timing
        if (!MessageDigest.isEqual(hmac(payload), given)) throw new IllegalArgumentException("forged or edited permit");
        String[] f = payload.split("\\|");
        if (f.length != 4) throw new IllegalArgumentException("malformed permit");
        if (Long.parseLong(f[0]) != loggedInUserId) throw new IllegalArgumentException("permit belongs to another user");
        if (Long.parseLong(f[1]) != eventId) throw new IllegalArgumentException("permit is for another event");
        if (Instant.now().getEpochSecond() > Long.parseLong(f[2])) throw new IllegalArgumentException("permit expired");
        // single use is enforced in reserve.lua
        return new Permit(loggedInUserId, eventId, f[3]);
    }

    private byte[] hmac(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
