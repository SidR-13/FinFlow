package com.finflow.security;

import com.finflow.config.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers, for a short time, that one API key matched one stored bcrypt hash, so the 50 ms bcrypt check is not repeated
 * on every request (docs/decisions/0012). It decides nothing else: the caller still reads the key from the database on
 * every request, so a revoked key is rejected at once. A wrong key never matches and is never stored.
 * Only a SHA-256 digest of the key is kept, never the key.
 */
@Component
public class VerifiedKeyCache {

    private final PasswordEncoder encoder;
    private final Duration ttl;
    private final Clock clock;
    private final Map<String, Instant> verifiedUntil;

    @Autowired
    public VerifiedKeyCache(PasswordEncoder encoder, AppProperties props) {
        this(encoder, props.getApiKey().getVerifiedCacheTtl(), props.getApiKey().getVerifiedCacheMaxEntries(),
                Clock.systemUTC());
    }

    public VerifiedKeyCache(PasswordEncoder encoder, Duration ttl, int maxEntries, Clock clock) {
        this.encoder = encoder;
        this.ttl = ttl;
        this.clock = clock;
        // Least recently used first, so that the oldest entry goes when the limit is reached.
        this.verifiedUntil = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Instant> eldest) {
                return size() > maxEntries;
            }
        };
    }

    public boolean matches(String rawKey, String storedHash) {
        if (ttl.isZero() || ttl.isNegative()) {
            return encoder.matches(rawKey, storedHash);
        }
        // Bound to the stored hash: if the key's hash is ever replaced, an old entry no longer applies.
        String entry = sha256(rawKey) + "|" + storedHash;
        Instant now = clock.instant();
        synchronized (verifiedUntil) {
            Instant until = verifiedUntil.get(entry);
            if (until != null && until.isAfter(now)) {
                return true;
            }
        }
        boolean matched = encoder.matches(rawKey, storedHash); // outside the lock: it takes 50 ms
        if (matched) {
            synchronized (verifiedUntil) {
                verifiedUntil.put(entry, now.plus(ttl));
            }
        }
        return matched;
    }

    public int size() {
        synchronized (verifiedUntil) {
            return verifiedUntil.size();
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
