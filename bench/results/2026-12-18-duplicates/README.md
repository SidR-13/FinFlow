# Simultaneous duplicate requests, final code

Laptop results (Apple M5, 10 CPUs, 16 GiB), not production numbers. See `environment.txt`.
Code: the final code of this branch (API-key cache included). Three runs of each case; every run is kept.

Each "key" is sent `COPIES` times in one `http.batch`, so the copies arrive at the same moment. After each
run the database is checked (`bench/integrity.sql`): how many payments exist per key, and whether any key has
a duplicate.

| Case | Copies per key | Keys per second | Keys | Payment rows − keys with a 201 | Duplicate keys in DB |
|---|---|---|---|---|---|
| e-dup10-apikey | 10 | 10 | 450–451 | 0 | 0 |
| e-dup100-apikey | 100 | 1 | 46 | 0 | 0 |
| e-dup10-jwt | 10 | 40 | 1,800 | 0 | 0 |
| e-dup100-jwt | 100 | 4 | 180–181 | 1 in each of the 3 runs | 0 |

What held in all 12 runs: **no key ever produced more than one payment** (0 duplicate keys), every key that
got a 201 got the same body in every 201 (0 keys with differing bodies), no 429 and no 5xx (counted by k6), and the ledger check found
nothing wrong.

## One case is not a valid test of the responses: e-dup100-jwt

In this case 72–73 % of the requests (13,208 of 18,000 in run 1) got **no HTTP response at all** (k6 status 0),
so 131–132 of about 180 keys never saw a 201 and only 48–50 did. The server logged nothing that we kept, and k6 was
not set to record the error kind, so **the cause is not isolated**: it could be the load generator (400 simultaneous
connections per second from one process) or the server's connection limits. In each of the three runs one payment row exists
for a key whose 201 the client never received (the key with a lost response); with 5xx and other 4xx at 0, that is consistent with a lost response, but it was not confirmed. This does not show a
duplicate, but it means the case did not check bodies for most keys. The other three cases had no lost responses.
It is reported as it came out and not repeated.
