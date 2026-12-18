-- SHA-256 of the request that created the payment, used to reject a reused idempotency key with a
-- different body. NULL for payments that existed before this column; those are not checked.
ALTER TABLE payments ADD COLUMN request_hash VARCHAR(64);
