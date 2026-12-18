# Do payment requests sent with a dashboard token count against the per-minute limit?

Test: `RateLimitTest.whatHappensToPaymentRequestsSentWithADashboardToken`, run with the limit set to 3 per
minute (`app.rate-limit.payments-per-minute=3`), against a real Postgres and Redis (Testcontainers).
One merchant, logged in with a dashboard token (no API key), requests inside one clock minute.

| Request | Statuses |
|---|---|
| 6 × `GET /api/v1/payments` | 200, 200, 200, 200, 200, 200 |
| 6 × `POST /api/v1/payments` (new payment each) | 201, 201, 201, 201, 201, 201 |

Result: **no request was limited**. The existing test (`requestsOverTheConfiguredLimitGet429`) shows that the same
limit of 3 returns 429 from the fourth request when an API key is used. The limit is applied in
`ApiKeyAuthFilter`, so it applies only to API-key requests.

No decision is recorded here yet. The two options are to apply the limit to dashboard tokens as well, or to
document that it applies to API keys only. The test currently asserts the observed behaviour (never 429) and
would be changed together with that decision.
