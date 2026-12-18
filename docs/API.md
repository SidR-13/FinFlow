# FinFlow API reference

For the design behind these endpoints see the [README](../README.md). Dashboard users authenticate with a JWT (`Authorization: Bearer`) and merchant servers with an API key (`X-API-Key`). Payment endpoints accept either one.

All payment mutation endpoints require an `Idempotency-Key` header (client-generated UUID). Payment endpoints accept an API key (`X-API-Key`) and also a dashboard token (`Authorization: Bearer {jwt}`); the per-minute rate limit applies to API keys only. Dashboard endpoints authenticate via `Authorization: Bearer {jwt}`.

## Authentication

**Login**
```
POST /api/auth/login
Content-Type: application/json

{
  "email": "demo@finflow.dev",
  "password": "password123"
}
```
```json
{
  "token": "eyJhbGci...",
  "merchantId": "uuid",
  "email": "demo@finflow.dev",
  "name": "Demo Corp"
}
```

## Payments

**Create a payment**
```
POST /api/v1/payments
X-API-Key: pk_live_...
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000
Content-Type: application/json

{
  "amount": 150000,
  "currency": "USD",
  "description": "Enterprise license Q3"
}
```
```json
{
  "id": "uuid",
  "amount": 150000,
  "currency": "USD",
  "status": "SUCCEEDED",
  "fraudScore": 0,
  "fraudFlags": [],
  "createdAt": "2026-05-23T10:14:00Z"
}
```

Amounts are in the smallest currency unit (cents). Once the first request has completed, repeating it with the same `Idempotency-Key` returns the same payment with HTTP 201. A duplicate sent while the first is still processing gets HTTP 409 with `Retry-After: 1`.

**`429 MERCHANT_BUSY`** (with `Retry-After: 1`) means too many of your payments were already in progress. No payment was created; send the request again with the same `Idempotency-Key`.

```json
{ "error": "MERCHANT_BUSY", "message": "Too many payments in progress for this merchant. Retry with the same idempotency key." }
```

**Limitation: this limit is per application instance.** Each instance allows 3 payments per merchant in flight, so with N instances a merchant can have 3×N. It protects each instance's own connection pool; it is not a global quota. With a pool of 10, four merchants stuck at the same moment can still exhaust one instance's pool.

**Get payment**
```
GET /api/v1/payments/{id}
X-API-Key: pk_live_...
```

**List payments**
```
GET /api/v1/payments?page=0&size=20
X-API-Key: pk_live_...
```

**Refund**
```
POST /api/v1/payments/{id}/refund
X-API-Key: pk_live_...

{
  "amount": 50000,
  "reason": "Customer request"
}
```

## Ledger

**Get balance**
```
GET /api/v1/ledger/balance
Authorization: Bearer {jwt}
```
```json
{
  "balanceCents": 5990699,
  "currency": "USD"
}
```

**Get entries for a payment**
```
GET /api/v1/ledger/{paymentId}
Authorization: Bearer {jwt}
```

## Fraud

**List fraud alerts**
```
GET /api/v1/fraud/alerts
Authorization: Bearer {jwt}
```

**Get fraud analysis for a payment**
```
GET /api/v1/fraud/{paymentId}
Authorization: Bearer {jwt}
```

## Webhooks

**Configure webhook endpoint**
```
POST /api/v1/webhooks/config
Authorization: Bearer {jwt}

{
  "webhookUrl": "https://your-endpoint.com/webhook",
  "webhookSecret": "your-signing-secret"
}
```

**List webhook events**
```
GET /api/v1/webhooks/events
Authorization: Bearer {jwt}
```

**Retry a dead-lettered event**
```
POST /api/v1/webhooks/events/{id}/retry
Authorization: Bearer {jwt}
```

## API Keys

**Generate API key**
```
POST /api/v1/keys
Authorization: Bearer {jwt}
```
```json
{
  "prefix": "pk_test_example_",
  "apiKey": "pk_test_example_not_a_real_key",
  "active": true,
  "createdAt": "2026-05-25T..."
}
```
The full `apiKey` value is shown exactly once and is never stored. If lost, the key must be revoked and regenerated.

**List API keys**
```
GET /api/v1/keys
Authorization: Bearer {jwt}
```

**Revoke API key**
```
DELETE /api/v1/keys/{id}
Authorization: Bearer {jwt}
```

---
