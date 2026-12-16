package com.finflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * SHA-256 over the request fields, encoded as a JSON array so that field boundaries cannot be confused.
 * Fields are compared exactly as received: a retry must send the same values, metadata text included.
 */
final class RequestFingerprint {

    private static final ObjectMapper JSON = new ObjectMapper();

    private RequestFingerprint() {
    }

    static String of(long amountCents, String currency, String description, String metadata) {
        try {
            byte[] canonical = JSON.writeValueAsString(Arrays.asList(amountCents, currency, description, metadata))
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Could not fingerprint the request", e);
        }
    }
}
