# 0009: One live-metrics stream per signed-in browser tab

## Problem

The dashboard updates its figures from a server-sent event stream. The stream used to be opened by the dashboard page,
so leaving the page cancelled a request in flight, which showed up as a failed request in the browser checks.

## Options

| Option | How it behaves | For | Against |
|---|---|---|---|
| **(a) One stream for as long as the signed-in layout is shown** | Opened once per tab; changing pages keeps it | No cancelled request on navigation; the dashboard has fresh figures when you return to it | Every signed-in tab costs the server a push every 5 s, also on pages that show no metrics |
| (b) Open the stream only on the dashboard | Opened on arrival, closed on leaving | The server works only while somebody can see the result | Each visit cancels and reopens a request; the first push arrives 5 s after arrival |

## Decision

Option (a). The demo has few users, and it keeps page changes free of cancelled requests. Option (b) is the better
choice once the number of open tabs matters.

## What it costs

- Per open tab: one held HTTP request and, every 5 s, 9 database queries (volume, four status counts, total count,
  fraud alerts, ledger balance, refunded amount). The load was not measured.
- Two tabs of the same merchant are two streams; nothing is shared between them.
- Browsers allow only a few HTTP/1.1 connections per origin (commonly six), and each stream holds one. Several open
  tabs could therefore stall further requests. Not tested.

## How a stream ends

- After 60 pushes (about 5 minutes) the server closes it, and the page reconnects 5 s later.
- A stream opened with a login token is closed when that token expires, and the reconnect is refused. The token is not
  looked at again for any other reason.
- A stream opened with an API key has no expiry, and revoking the key does not close a stream that is already open. It
  ends at the 5-minute limit.

The security configuration permits the `ASYNC` dispatch, which is the server's own second pass to finish a stream. The
request that opens the stream is still authenticated (`MetricsStreamTest`).
