package com.finflow;

import com.finflow.security.VerifiedKeyCache;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The cache only remembers that this exact key matched this exact stored hash; it never decides who may pay. */
class VerifiedKeyCacheTest {

    private static final String KEY = "pk_live_abcdefghijklmnopqrstuvwxyz012345";

    /** A real bcrypt encoder (cheap strength) that counts how often it is asked. */
    private static class Counting implements PasswordEncoder {
        final AtomicInteger calls = new AtomicInteger();
        private final BCryptPasswordEncoder real = new BCryptPasswordEncoder(4);

        public String encode(CharSequence raw) { return real.encode(raw); }

        public boolean matches(CharSequence raw, String hash) {
            calls.incrementAndGet();
            return real.matches(raw, hash);
        }
    }

    private final Counting encoder = new Counting();
    private final String hash = encoder.encode(KEY);
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final Clock clock = new Clock() {
        public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId zone) { return this; }
        public Instant instant() { return now.get(); }
    };

    @Test
    void aKeyThatMatchedIsNotCheckedWithBcryptAgain() {
        var cache = new VerifiedKeyCache(encoder, Duration.ofMinutes(10), 100, clock);

        assertThat(cache.matches(KEY, hash)).isTrue();
        assertThat(cache.matches(KEY, hash)).isTrue();
        assertThat(cache.matches(KEY, hash)).isTrue();

        assertThat(encoder.calls).hasValue(1);
    }

    @Test
    void aWrongKeyIsAlwaysCheckedAndNeverRemembered() {
        var cache = new VerifiedKeyCache(encoder, Duration.ofMinutes(10), 100, clock);
        String wrong = KEY.substring(0, 16) + "x".repeat(KEY.length() - 16);

        assertThat(cache.matches(KEY, hash)).isTrue();
        assertThat(cache.matches(wrong, hash)).isFalse();
        assertThat(cache.matches(wrong, hash)).isFalse();

        assertThat(encoder.calls).hasValue(3);
    }

    @Test
    void aDifferentStoredHashForTheSameKeyIsCheckedAgain() {
        var cache = new VerifiedKeyCache(encoder, Duration.ofMinutes(10), 100, clock);
        String replaced = encoder.encode("pk_live_some_other_key_that_replaced_it_1");

        assertThat(cache.matches(KEY, hash)).isTrue();
        assertThat(cache.matches(KEY, replaced)).isFalse();
    }

    @Test
    void anEntryExpires() {
        var cache = new VerifiedKeyCache(encoder, Duration.ofMinutes(10), 100, clock);

        cache.matches(KEY, hash);
        now.set(now.get().plus(Duration.ofMinutes(10)).plusSeconds(1));
        cache.matches(KEY, hash);

        assertThat(encoder.calls).hasValue(2);
    }

    @Test
    void theCacheHoldsAtMostTheConfiguredNumberOfKeys() {
        var cache = new VerifiedKeyCache(encoder, Duration.ofMinutes(10), 2, clock);
        String[] keys = {KEY, "pk_live_second_key_0000000000000000001", "pk_live_third_key_00000000000000000002"};
        String[] hashes = {hash, encoder.encode(keys[1]), encoder.encode(keys[2])};
        for (int i = 0; i < 3; i++) cache.matches(keys[i], hashes[i]);
        int before = encoder.calls.get();

        cache.matches(keys[0], hashes[0]); // the oldest was dropped, so bcrypt runs again

        assertThat(encoder.calls.get()).isEqualTo(before + 1);
        assertThat(cache.size()).isLessThanOrEqualTo(2);
    }

    @Test
    void aZeroTtlTurnsTheCacheOff() {
        var cache = new VerifiedKeyCache(encoder, Duration.ZERO, 100, clock);

        cache.matches(KEY, hash);
        cache.matches(KEY, hash);

        assertThat(encoder.calls).hasValue(2);
    }
}
