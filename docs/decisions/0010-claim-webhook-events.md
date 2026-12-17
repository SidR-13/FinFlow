# 0010: Claim a webhook event before sending it

## Problem

The scheduler read the due events and sent them without marking them as taken, so two instances could read the same
event and both send it. The dashboard's manual retry could also send an event the scheduler was sending at that moment.

`WebhookDoubleDeliveryTest` reproduces both: the receiver holds the first delivery open while the second sender runs.
Before the change each event arrived twice (`docs/audit/phase4/webhook-double-delivery-before.txt`).

## Options

| Option | How it behaves | For | Against |
|---|---|---|---|
| **(a) Lease: a `claimed_until` column set by a conditional `UPDATE`** | A sender takes the event with one committed statement, sends with no transaction open, saves the outcome, clears the claim | No connection or row lock held while waiting on the merchant's endpoint; works for the scheduler and manual retry | A new column; a dead instance's events wait until the lease ends; the lease length is a judgement |
| (b) `SELECT ... FOR UPDATE SKIP LOCKED`, lock held while sending | Other instances skip locked rows | No new column; a dead instance's lock is freed with its connection | A database connection and transaction stay open for each call to an endpoint we do not control, up to the 5 s timeouts. A manual retry that writes the row would wait behind it |
| (c) One scheduler for all instances (a distributed lock such as ShedLock, or a designated instance) | Only one instance polls | Simple to reason about | A new dependency or role; delivery does not spread across instances; manual retry still needs its own guard |

A message broker was not considered: nothing measured so far needs one.

## Decision

Option (a). `SKIP LOCKED` is not needed: the claim is a single-row `UPDATE` that commits at once. PostgreSQL makes a
second `UPDATE` of the same row wait for the first and then re-check its condition, so it changes no row.

- The lease is 60 s, set and checked with the database clock, so differences between instance clocks do not matter.
- The scheduler claims one event at a time, just before sending it.
- A manual retry of a claimed event sends nothing and returns the event as it is.
- `deliver` no longer runs in a transaction.

## Trade-offs and limits

- **Delivery is at least once, not exactly once.** An instance that dies after the endpoint received the event and
  before the outcome was saved leaves the event due; it is sent again after the lease. Receivers should ignore a
  repeated `X-FinFlow-Delivery` id.
- A call that outlasts the 60 s lease could be sent again by another instance, and the first sender would then clear
  the second's claim. The 5 s connect and read timeouts make this unlikely, but the read timeout applies to each read,
  not to the whole call. Not tested.
- A dead instance's claimed event is delayed by up to 60 s.
- Instances still running the old code ignore claims, so duplicates remain possible while old and new run together.
- Delivery within one instance is still one event after another.

## Evidence

`WebhookDoubleDeliveryTest`: two instances send one event once; a manual retry during delivery sends nothing; a claim
left behind is taken over after it lapses (simulated by setting the column, not by killing a process). Both instances
run in one JVM and share a real PostgreSQL. Two containers behind a proxy are a later step.
