package com.finflow.exception;

public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(String idempotencyKey) {
        super("A request with idempotency key '" + idempotencyKey + "' is already in-flight");
    }
}
