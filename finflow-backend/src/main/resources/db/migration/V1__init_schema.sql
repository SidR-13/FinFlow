-- =============================================================
-- FinFlow Schema — V1
-- All monetary amounts in BIGINT (cents). All timestamps UTC.
-- =============================================================

CREATE TABLE merchants (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name            VARCHAR(255) NOT NULL,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    webhook_url     VARCHAR(500),
    webhook_secret  VARCHAR(255),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_merchants_email ON merchants (email);

-- ---------------------------------------------------------------

CREATE TABLE api_keys (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    merchant_id   UUID        NOT NULL REFERENCES merchants (id) ON DELETE CASCADE,
    key_hash      VARCHAR(255) NOT NULL UNIQUE,
    prefix        VARCHAR(20)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    last_used_at  TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_api_keys_merchant ON api_keys (merchant_id);
CREATE INDEX idx_api_keys_prefix   ON api_keys (prefix);

-- ---------------------------------------------------------------

CREATE TYPE payment_status AS ENUM (
    'PENDING',
    'PROCESSING',
    'SUCCEEDED',
    'FAILED',
    'REFUNDED',
    'PARTIALLY_REFUNDED'
);

CREATE TABLE payments (
    id               UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    merchant_id      UUID           NOT NULL REFERENCES merchants (id),
    amount           BIGINT         NOT NULL CHECK (amount > 0),
    currency         CHAR(3)        NOT NULL DEFAULT 'USD',
    status           payment_status NOT NULL DEFAULT 'PENDING',
    idempotency_key  VARCHAR(255)   NOT NULL,
    description      VARCHAR(500),
    metadata         JSONB,
    fraud_score      INTEGER        CHECK (fraud_score BETWEEN 0 AND 100),
    fraud_flags      TEXT[],
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX idx_payments_idempotency ON payments (merchant_id, idempotency_key);
CREATE INDEX idx_payments_merchant           ON payments (merchant_id);
CREATE INDEX idx_payments_status             ON payments (status);
CREATE INDEX idx_payments_created_at         ON payments (created_at DESC);

-- ---------------------------------------------------------------

CREATE TYPE entry_type   AS ENUM ('DEBIT', 'CREDIT');
CREATE TYPE account_type AS ENUM ('REVENUE', 'RECEIVABLE', 'REFUND', 'FEE');

CREATE TABLE ledger_entries (
    id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id   UUID         NOT NULL REFERENCES payments (id),
    account_type account_type NOT NULL,
    entry_type   entry_type   NOT NULL,
    amount       BIGINT       NOT NULL CHECK (amount > 0),
    currency     CHAR(3)      NOT NULL DEFAULT 'USD',
    description  VARCHAR(500),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ledger_payment ON ledger_entries (payment_id);
CREATE INDEX idx_ledger_created ON ledger_entries (created_at DESC);

-- ---------------------------------------------------------------

CREATE TYPE refund_status AS ENUM ('PENDING', 'SUCCEEDED', 'FAILED');

CREATE TABLE refunds (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id  UUID          NOT NULL REFERENCES payments (id),
    amount      BIGINT        NOT NULL CHECK (amount > 0),
    reason      VARCHAR(500),
    status      refund_status NOT NULL DEFAULT 'PENDING',
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_refunds_payment ON refunds (payment_id);

-- ---------------------------------------------------------------

CREATE TYPE webhook_status AS ENUM ('PENDING', 'DELIVERED', 'FAILED', 'DEAD_LETTER');

CREATE TABLE webhook_events (
    id            UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    merchant_id   UUID           NOT NULL REFERENCES merchants (id),
    payment_id    UUID           REFERENCES payments (id),
    event_type    VARCHAR(50)    NOT NULL,
    payload       JSONB          NOT NULL,
    status        webhook_status NOT NULL DEFAULT 'PENDING',
    attempts      INTEGER        NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_webhook_merchant      ON webhook_events (merchant_id);
CREATE INDEX idx_webhook_status_retry  ON webhook_events (status, next_retry_at)
    WHERE status IN ('PENDING', 'FAILED');
CREATE INDEX idx_webhook_payment       ON webhook_events (payment_id);
