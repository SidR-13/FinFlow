-- =============================================================
-- FinFlow — V8 Seed Data
-- Populates demo data for every feature of the application.
-- Idempotent: entire block skipped if demo@finflow.dev exists.
-- All amounts in BIGINT cents. All timestamps TIMESTAMPTZ UTC.
-- =============================================================

DO $$
DECLARE
  -- Merchant IDs
  demo_id  UUID := gen_random_uuid();
  acme_id  UUID := gen_random_uuid();

  -- Normal payment IDs (all SUCCEEDED)
  p_coffee      UUID := gen_random_uuid();
  p_software    UUID := gen_random_uuid();
  p_cloud       UUID := gen_random_uuid();
  p_domain      UUID := gen_random_uuid();  -- will be REFUNDED
  p_consulting  UUID := gen_random_uuid();
  p_marketing   UUID := gen_random_uuid();
  p_eu_vendor   UUID := gen_random_uuid();
  p_hardware    UUID := gen_random_uuid();
  p_saas        UUID := gen_random_uuid();
  p_uk          UUID := gen_random_uuid();

  -- High-value payment IDs (elevated fraud score, SUCCEEDED/PARTIALLY_REFUNDED)
  p_enterprise  UUID := gen_random_uuid();  -- will be PARTIALLY_REFUNDED
  p_support     UUID := gen_random_uuid();
  p_infra       UUID := gen_random_uuid();

  -- Fraud-rejected payment IDs (score 80+, FAILED)
  p_wire        UUID := gen_random_uuid();
  p_realestate  UUID := gen_random_uuid();

  -- Recent payment IDs (last 7 days, SUCCEEDED)
  p_office      UUID := gen_random_uuid();
  p_legal       UUID := gen_random_uuid();
  p_accounting  UUID := gen_random_uuid();
  p_equipment   UUID := gen_random_uuid();
  p_lunch       UUID := gen_random_uuid();

BEGIN
  IF NOT EXISTS (SELECT 1 FROM merchants WHERE email = 'demo@finflow.dev') THEN

    -- ===========================================================
    -- 1. MERCHANTS
    -- ===========================================================

    INSERT INTO merchants (id, name, email, password_hash, webhook_url, webhook_secret, active)
    VALUES
      (demo_id, 'Demo Corp',      'demo@finflow.dev', '$2a$10$1X8lnUqUNHQhk9.R5OMs5..Qg.drXRYZgNMHHhJkhwfWnnLKInaCu',
       'https://webhook.site/demo-finflow', 'whsec_demo_secret_key_finflow_2026', TRUE),
      (acme_id, 'Acme Payments',  'acme@finflow.dev', '$2a$10$JCZg5syj6LvxyiXyfGYMRe/UibHoMtaIrn6mXfcbVzv/rYAZ17AjC',
       NULL, NULL, TRUE);

    -- ===========================================================
    -- 2. API KEY (Demo Corp)
    -- Raw key: pk_live_demo_testkey_0001
    -- ===========================================================

    INSERT INTO api_keys (merchant_id, key_hash, prefix, active, last_used_at)
    VALUES (
      demo_id,
      '$2a$10$.JOBzpmMaPp.4x2bL1XC1ex.uhNbek90aiYAQ3bz8DNXR6l7hfAVu',
      'pk_live_demo',
      TRUE,
      NOW() - INTERVAL '2 hours'
    );

    -- ===========================================================
    -- 3. PAYMENTS — Demo Corp
    -- ===========================================================

    -- Normal payments: score 0, all SUCCEEDED
    INSERT INTO payments (id, merchant_id, amount, currency, status, idempotency_key, description, fraud_score, fraud_flags, created_at, updated_at)
    VALUES
      (p_coffee,     demo_id,  4500,   'USD', 'SUCCEEDED'::payment_status, 'idem-coffee-001',     'Coffee subscription',          0,  '{}', NOW() - INTERVAL '29 days', NOW() - INTERVAL '29 days'),
      (p_software,   demo_id,  29900,  'USD', 'SUCCEEDED'::payment_status, 'idem-software-001',   'Software license',             0,  '{}', NOW() - INTERVAL '27 days', NOW() - INTERVAL '27 days'),
      (p_cloud,      demo_id,  120000, 'USD', 'SUCCEEDED'::payment_status, 'idem-cloud-001',      'Cloud hosting Q1',             0,  '{}', NOW() - INTERVAL '25 days', NOW() - INTERVAL '25 days'),
      (p_domain,     demo_id,  8999,   'USD', 'REFUNDED'::payment_status,  'idem-domain-001',     'Domain renewal',               0,  '{}', NOW() - INTERVAL '23 days', NOW() - INTERVAL '22 days'),
      (p_consulting, demo_id,  250000, 'USD', 'SUCCEEDED'::payment_status, 'idem-consulting-001', 'Consulting retainer',          0,  '{}', NOW() - INTERVAL '21 days', NOW() - INTERVAL '21 days'),
      (p_marketing,  demo_id,  45000,  'USD', 'SUCCEEDED'::payment_status, 'idem-marketing-001',  'Marketing tools',              0,  '{}', NOW() - INTERVAL '19 days', NOW() - INTERVAL '19 days'),
      (p_eu_vendor,  demo_id,  7500,   'EUR', 'SUCCEEDED'::payment_status, 'idem-euvendor-001',   'EU vendor payment',            0,  '{}', NOW() - INTERVAL '17 days', NOW() - INTERVAL '17 days'),
      (p_hardware,   demo_id,  320000, 'USD', 'SUCCEEDED'::payment_status, 'idem-hardware-001',   'Hardware purchase',            0,  '{}', NOW() - INTERVAL '15 days', NOW() - INTERVAL '15 days'),
      (p_saas,       demo_id,  19900,  'USD', 'SUCCEEDED'::payment_status, 'idem-saas-001',       'SaaS subscription',            0,  '{}', NOW() - INTERVAL '13 days', NOW() - INTERVAL '13 days'),
      (p_uk,         demo_id,  89900,  'GBP', 'SUCCEEDED'::payment_status, 'idem-uk-001',         'UK contractor payment',        0,  '{}', NOW() - INTERVAL '11 days', NOW() - INTERVAL '11 days');

    -- High-value payments: elevated fraud scores (flagged but not blocked)
    INSERT INTO payments (id, merchant_id, amount, currency, status, idempotency_key, description, fraud_score, fraud_flags, created_at, updated_at)
    VALUES
      (p_enterprise, demo_id, 1200000, 'USD', 'PARTIALLY_REFUNDED'::payment_status, 'idem-enterprise-001', 'Enterprise license',      55, ARRAY['HIGH_AMOUNT'],                  NOW() - INTERVAL '10 days', NOW() - INTERVAL '9 days'),
      (p_support,    demo_id,  850000, 'USD', 'SUCCEEDED'::payment_status,           'idem-support-001',    'Annual support contract', 50, ARRAY['HIGH_AMOUNT'],                  NOW() - INTERVAL '8 days',  NOW() - INTERVAL '8 days'),
      (p_infra,      demo_id, 1500000, 'USD', 'SUCCEEDED'::payment_status,           'idem-infra-001',      'Infrastructure upgrade',  53, ARRAY['HIGH_AMOUNT'],                  NOW() - INTERVAL '6 days',  NOW() - INTERVAL '6 days');

    -- Fraud-rejected payments: score 80+, FAILED
    INSERT INTO payments (id, merchant_id, amount, currency, status, idempotency_key, description, fraud_score, fraud_flags, created_at, updated_at)
    VALUES
      (p_wire,      demo_id, 7500000, 'USD', 'FAILED'::payment_status, 'idem-wire-001',      'Suspicious wire transfer',  90, ARRAY['HIGH_AMOUNT', 'VERY_HIGH_AMOUNT', 'VELOCITY_EXCEEDED'], NOW() - INTERVAL '5 days', NOW() - INTERVAL '5 days'),
      (p_realestate,demo_id, 6000000, 'USD', 'FAILED'::payment_status, 'idem-realestate-001','Real estate deposit',        85, ARRAY['HIGH_AMOUNT', 'VERY_HIGH_AMOUNT'],                     NOW() - INTERVAL '3 days', NOW() - INTERVAL '3 days');

    -- Recent payments: last 7 days, SUCCEEDED
    INSERT INTO payments (id, merchant_id, amount, currency, status, idempotency_key, description, fraud_score, fraud_flags, created_at, updated_at)
    VALUES
      (p_office,     demo_id,  32000,  'USD', 'SUCCEEDED'::payment_status, 'idem-office-001',     'Office supplies',         0,  '{}', NOW() - INTERVAL '4 days',    NOW() - INTERVAL '4 days'),
      (p_legal,      demo_id,  450000, 'USD', 'SUCCEEDED'::payment_status, 'idem-legal-001',      'Legal services',          0,  '{}', NOW() - INTERVAL '3 days',    NOW() - INTERVAL '3 days'),
      (p_accounting, demo_id,  65000,  'USD', 'SUCCEEDED'::payment_status, 'idem-accounting-001', 'Accounting software',     0,  '{}', NOW() - INTERVAL '2 days',    NOW() - INTERVAL '2 days'),
      (p_equipment,  demo_id,  980000, 'USD', 'SUCCEEDED'::payment_status, 'idem-equipment-001',  'Equipment lease',         30, ARRAY['HIGH_AMOUNT'],          NOW() - INTERVAL '1 day',     NOW() - INTERVAL '1 day'),
      (p_lunch,      demo_id,  18000,  'USD', 'SUCCEEDED'::payment_status, 'idem-lunch-001',      'Team lunch',              0,  '{}', NOW(),                        NOW());

    -- ===========================================================
    -- 4. LEDGER ENTRIES
    -- Double-entry: DEBIT RECEIVABLE + CREDIT REVENUE per payment.
    -- For refunds: DEBIT REFUND + CREDIT RECEIVABLE.
    -- Applies to all non-FAILED payments.
    -- ===========================================================

    INSERT INTO ledger_entries (payment_id, account_type, entry_type, amount, currency, description, created_at)
    VALUES
      -- Coffee
      (p_coffee,     'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  4500,   'USD', 'Receivable — Coffee subscription',          NOW() - INTERVAL '29 days'),
      (p_coffee,     'REVENUE'::account_type,    'CREDIT'::entry_type, 4500,   'USD', 'Revenue — Coffee subscription',             NOW() - INTERVAL '29 days'),
      -- Software license
      (p_software,   'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  29900,  'USD', 'Receivable — Software license',             NOW() - INTERVAL '27 days'),
      (p_software,   'REVENUE'::account_type,    'CREDIT'::entry_type, 29900,  'USD', 'Revenue — Software license',                NOW() - INTERVAL '27 days'),
      -- Cloud hosting
      (p_cloud,      'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  120000, 'USD', 'Receivable — Cloud hosting Q1',             NOW() - INTERVAL '25 days'),
      (p_cloud,      'REVENUE'::account_type,    'CREDIT'::entry_type, 120000, 'USD', 'Revenue — Cloud hosting Q1',               NOW() - INTERVAL '25 days'),
      -- Domain renewal (REFUNDED — record original then refund)
      (p_domain,     'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  8999,   'USD', 'Receivable — Domain renewal',               NOW() - INTERVAL '23 days'),
      (p_domain,     'REVENUE'::account_type,    'CREDIT'::entry_type, 8999,   'USD', 'Revenue — Domain renewal',                  NOW() - INTERVAL '23 days'),
      (p_domain,     'REFUND'::account_type,     'DEBIT'::entry_type,  8999,   'USD', 'Refund — Domain renewal (full)',            NOW() - INTERVAL '22 days'),
      (p_domain,     'RECEIVABLE'::account_type, 'CREDIT'::entry_type, 8999,   'USD', 'Receivable reversal — Domain renewal',     NOW() - INTERVAL '22 days'),
      -- Consulting
      (p_consulting, 'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  250000, 'USD', 'Receivable — Consulting retainer',          NOW() - INTERVAL '21 days'),
      (p_consulting, 'REVENUE'::account_type,    'CREDIT'::entry_type, 250000, 'USD', 'Revenue — Consulting retainer',             NOW() - INTERVAL '21 days'),
      -- Marketing tools
      (p_marketing,  'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  45000,  'USD', 'Receivable — Marketing tools',              NOW() - INTERVAL '19 days'),
      (p_marketing,  'REVENUE'::account_type,    'CREDIT'::entry_type, 45000,  'USD', 'Revenue — Marketing tools',                 NOW() - INTERVAL '19 days'),
      -- EU vendor (EUR)
      (p_eu_vendor,  'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  7500,   'EUR', 'Receivable — EU vendor payment',            NOW() - INTERVAL '17 days'),
      (p_eu_vendor,  'REVENUE'::account_type,    'CREDIT'::entry_type, 7500,   'EUR', 'Revenue — EU vendor payment',               NOW() - INTERVAL '17 days'),
      -- Hardware purchase
      (p_hardware,   'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  320000, 'USD', 'Receivable — Hardware purchase',            NOW() - INTERVAL '15 days'),
      (p_hardware,   'REVENUE'::account_type,    'CREDIT'::entry_type, 320000, 'USD', 'Revenue — Hardware purchase',               NOW() - INTERVAL '15 days'),
      -- SaaS subscription
      (p_saas,       'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  19900,  'USD', 'Receivable — SaaS subscription',            NOW() - INTERVAL '13 days'),
      (p_saas,       'REVENUE'::account_type,    'CREDIT'::entry_type, 19900,  'USD', 'Revenue — SaaS subscription',               NOW() - INTERVAL '13 days'),
      -- UK contractor (GBP)
      (p_uk,         'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  89900,  'GBP', 'Receivable — UK contractor payment',        NOW() - INTERVAL '11 days'),
      (p_uk,         'REVENUE'::account_type,    'CREDIT'::entry_type, 89900,  'GBP', 'Revenue — UK contractor payment',           NOW() - INTERVAL '11 days'),
      -- Enterprise license (PARTIALLY_REFUNDED — original + partial refund)
      (p_enterprise, 'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  1200000,'USD', 'Receivable — Enterprise license',           NOW() - INTERVAL '10 days'),
      (p_enterprise, 'REVENUE'::account_type,    'CREDIT'::entry_type, 1200000,'USD', 'Revenue — Enterprise license',              NOW() - INTERVAL '10 days'),
      (p_enterprise, 'REFUND'::account_type,     'DEBIT'::entry_type,  50000,  'USD', 'Partial refund — Enterprise license',      NOW() - INTERVAL '9 days'),
      (p_enterprise, 'RECEIVABLE'::account_type, 'CREDIT'::entry_type, 50000,  'USD', 'Receivable reversal — Enterprise license', NOW() - INTERVAL '9 days'),
      -- Annual support contract
      (p_support,    'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  850000, 'USD', 'Receivable — Annual support contract',      NOW() - INTERVAL '8 days'),
      (p_support,    'REVENUE'::account_type,    'CREDIT'::entry_type, 850000, 'USD', 'Revenue — Annual support contract',         NOW() - INTERVAL '8 days'),
      -- Infrastructure upgrade
      (p_infra,      'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  1500000,'USD', 'Receivable — Infrastructure upgrade',       NOW() - INTERVAL '6 days'),
      (p_infra,      'REVENUE'::account_type,    'CREDIT'::entry_type, 1500000,'USD', 'Revenue — Infrastructure upgrade',          NOW() - INTERVAL '6 days'),
      -- Office supplies
      (p_office,     'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  32000,  'USD', 'Receivable — Office supplies',              NOW() - INTERVAL '4 days'),
      (p_office,     'REVENUE'::account_type,    'CREDIT'::entry_type, 32000,  'USD', 'Revenue — Office supplies',                 NOW() - INTERVAL '4 days'),
      -- Legal services
      (p_legal,      'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  450000, 'USD', 'Receivable — Legal services',               NOW() - INTERVAL '3 days'),
      (p_legal,      'REVENUE'::account_type,    'CREDIT'::entry_type, 450000, 'USD', 'Revenue — Legal services',                  NOW() - INTERVAL '3 days'),
      -- Accounting software
      (p_accounting, 'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  65000,  'USD', 'Receivable — Accounting software',          NOW() - INTERVAL '2 days'),
      (p_accounting, 'REVENUE'::account_type,    'CREDIT'::entry_type, 65000,  'USD', 'Revenue — Accounting software',             NOW() - INTERVAL '2 days'),
      -- Equipment lease
      (p_equipment,  'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  980000, 'USD', 'Receivable — Equipment lease',              NOW() - INTERVAL '1 day'),
      (p_equipment,  'REVENUE'::account_type,    'CREDIT'::entry_type, 980000, 'USD', 'Revenue — Equipment lease',                 NOW() - INTERVAL '1 day'),
      -- Team lunch
      (p_lunch,      'RECEIVABLE'::account_type, 'DEBIT'::entry_type,  18000,  'USD', 'Receivable — Team lunch',                   NOW()),
      (p_lunch,      'REVENUE'::account_type,    'CREDIT'::entry_type, 18000,  'USD', 'Revenue — Team lunch',                      NOW());

    -- ===========================================================
    -- 5. REFUNDS
    -- ===========================================================

    -- Full refund: domain renewal ($89.99)
    INSERT INTO refunds (payment_id, amount, reason, status, created_at)
    VALUES (p_domain, 8999, 'Customer requested cancellation', 'SUCCEEDED'::refund_status, NOW() - INTERVAL '22 days');

    -- Partial refund: enterprise license ($500.00)
    INSERT INTO refunds (payment_id, amount, reason, status, created_at)
    VALUES (p_enterprise, 50000, 'Partial credit — unused license seats', 'SUCCEEDED'::refund_status, NOW() - INTERVAL '9 days');

    -- ===========================================================
    -- 6. WEBHOOK EVENTS
    -- DELIVERED for events older than today, PENDING for today.
    -- ===========================================================

    INSERT INTO webhook_events (merchant_id, payment_id, event_type, payload, status, attempts, created_at)
    VALUES
      -- Older events: DELIVERED
      (demo_id, p_coffee,     'payment.succeeded',           jsonb_build_object('paymentId', p_coffee,     'amount', 4500,    'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '29 days'),
      (demo_id, p_software,   'payment.succeeded',           jsonb_build_object('paymentId', p_software,   'amount', 29900,   'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '27 days'),
      (demo_id, p_cloud,      'payment.succeeded',           jsonb_build_object('paymentId', p_cloud,      'amount', 120000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '25 days'),
      (demo_id, p_domain,     'payment.refunded',            jsonb_build_object('paymentId', p_domain,     'amount', 8999,    'currency', 'USD', 'status', 'REFUNDED'),           'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '22 days'),
      (demo_id, p_consulting, 'payment.succeeded',           jsonb_build_object('paymentId', p_consulting, 'amount', 250000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '21 days'),
      (demo_id, p_marketing,  'payment.succeeded',           jsonb_build_object('paymentId', p_marketing,  'amount', 45000,   'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '19 days'),
      (demo_id, p_eu_vendor,  'payment.succeeded',           jsonb_build_object('paymentId', p_eu_vendor,  'amount', 7500,    'currency', 'EUR', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '17 days'),
      (demo_id, p_hardware,   'payment.succeeded',           jsonb_build_object('paymentId', p_hardware,   'amount', 320000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '15 days'),
      (demo_id, p_saas,       'payment.succeeded',           jsonb_build_object('paymentId', p_saas,       'amount', 19900,   'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '13 days'),
      (demo_id, p_uk,         'payment.succeeded',           jsonb_build_object('paymentId', p_uk,         'amount', 89900,   'currency', 'GBP', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '11 days'),
      (demo_id, p_enterprise, 'payment.succeeded',           jsonb_build_object('paymentId', p_enterprise, 'amount', 1200000, 'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '10 days'),
      (demo_id, p_enterprise, 'payment.partially_refunded',  jsonb_build_object('paymentId', p_enterprise, 'amount', 50000,   'currency', 'USD', 'status', 'PARTIALLY_REFUNDED'), 'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '9 days'),
      (demo_id, p_support,    'payment.succeeded',           jsonb_build_object('paymentId', p_support,    'amount', 850000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '8 days'),
      (demo_id, p_infra,      'payment.succeeded',           jsonb_build_object('paymentId', p_infra,      'amount', 1500000, 'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '6 days'),
      (demo_id, p_wire,       'payment.failed',              jsonb_build_object('paymentId', p_wire,       'amount', 7500000, 'currency', 'USD', 'status', 'FAILED'),             'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '5 days'),
      (demo_id, p_office,     'payment.succeeded',           jsonb_build_object('paymentId', p_office,     'amount', 32000,   'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '4 days'),
      (demo_id, p_realestate, 'payment.failed',              jsonb_build_object('paymentId', p_realestate, 'amount', 6000000, 'currency', 'USD', 'status', 'FAILED'),             'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '3 days'),
      (demo_id, p_legal,      'payment.succeeded',           jsonb_build_object('paymentId', p_legal,      'amount', 450000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '3 days'),
      (demo_id, p_accounting, 'payment.succeeded',           jsonb_build_object('paymentId', p_accounting, 'amount', 65000,   'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '2 days'),
      (demo_id, p_equipment,  'payment.succeeded',           jsonb_build_object('paymentId', p_equipment,  'amount', 980000,  'currency', 'USD', 'status', 'SUCCEEDED'),          'DELIVERED'::webhook_status, 1, NOW() - INTERVAL '1 day'),
      -- Today: PENDING
      (demo_id, p_lunch,      'payment.succeeded',           jsonb_build_object('paymentId', p_lunch,      'amount', 18000,   'currency', 'USD', 'status', 'SUCCEEDED'),          'PENDING'::webhook_status,   0, NOW());

  END IF;
END $$;
