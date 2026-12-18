// Load test for creating and listing payments. Run through bench/run.py, which records the command.
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const SCENARIO = __ENV.SCENARIO; // unique | repeat | mixed | dup
const COPIES = Number(__ENV.COPIES || 1); // dup: identical requests sent at once for each key
const MAX_VUS = Number(__ENV.MAX_VUS || 2000);
const RATE = Number(__ENV.RATE); // requests started per second
const SEED = Number(__ENV.SEED);
const AUTH = __ENV.AUTH; // apikey | jwt
const BASE = __ENV.BASE_URL;
const WARMUP = Number(__ENV.WARMUP_S);
const DURATION = Number(__ENV.DURATION_S);
const merchants = JSON.parse(open('./.fixture.json')).slice(0, Number(__ENV.MERCHANTS));

const arrival = (seconds, startTime) => ({
  executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', duration: `${seconds}s`, startTime,
  preAllocatedVUs: 200, maxVUs: MAX_VUS, gracefulStop: '12s',
});

export const options = {
  scenarios: { warmup: arrival(WARMUP, '0s'), measure: arrival(DURATION, `${WARMUP + 5}s`) },
  summaryTrendStats: ['avg', 'min', 'p(50)', 'p(95)', 'p(99)', 'max'],
  discardResponseBodies: false,
  batch: 250, batchPerHost: 250, // so that one batch of copies is really sent together
};

const latency = new Trend('lat_all', true);
const latencyCreate = new Trend('lat_create', true);
const latencyList = new Trend('lat_list', true);
const counts = {};
for (const name of ['done', 'ok', 'c409', 'c429_busy', 'c429_other', 'c5xx', 'c4xx_other', 'no_response', 'repeats_sent', 'lists_sent', 'keys', 'keys_ok', 'keys_no_success', 'keys_bodies_differ']) {
  counts[name] = new Counter(`n_${name}`);
}

// A number in [0, 1) that depends only on the seed, the request number and the purpose.
function rand(i, salt) {
  let t = (SEED + Math.imul(i + 1, 0x6d2b79f5) + Math.imul(salt, 0x9e3779b1)) | 0;
  t = Math.imul(t ^ (t >>> 15), t | 1);
  t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
  return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
}

// In the repeat scenario about 20% of requests send an earlier request's key, from at most 20 back,
// so that some arrive while the first is still being processed.
function keyNumber(i) {
  let k = i;
  while (SCENARIO === 'repeat' && k > 0 && rand(k, 1) < 0.2) {
    k = Math.max(0, k - 1 - Math.floor(rand(k, 2) * 20));
  }
  return k;
}

export default function () {
  const phase = exec.scenario.name;
  const i = exec.scenario.iterationInTest;
  if (SCENARIO === 'dup') return duplicates(phase, i);
  const list = SCENARIO === 'mixed' && rand(i, 3) < 0.8;
  const k = list ? i : keyNumber(i);
  const merchant = merchants[Math.floor(rand(k, 4) * merchants.length)];
  const headers = AUTH === 'jwt' ? { Authorization: `Bearer ${merchant.jwt}` } : { 'X-API-Key': merchant.apiKey };

  const res = list
    ? http.get(`${BASE}/api/v1/payments?size=20`, { headers, timeout: '10s' })
    : http.post(`${BASE}/api/v1/payments`, JSON.stringify({ amount: 1000, currency: 'USD' }), {
        headers: { ...headers, 'Content-Type': 'application/json', 'Idempotency-Key': `${__ENV.RUN_ID}-${phase}-${k}` },
        timeout: '10s',
      });
  if (phase !== 'measure') return;

  if (list) counts.lists_sent.add(1);
  else if (k !== i) counts.repeats_sent.add(1);
  record(res, list);
}

function record(res, list) {
  latency.add(res.timings.duration);
  (list ? latencyList : latencyCreate).add(res.timings.duration);
  counts.done.add(1);
  const s = res.status;
  if (s === 200 || s === 201) counts.ok.add(1);
  else if (s === 409) counts.c409.add(1);
  else if (s === 429) counts[String(res.body).includes('MERCHANT_BUSY') ? 'c429_busy' : 'c429_other'].add(1);
  else if (s >= 500) counts.c5xx.add(1);
  else if (s >= 400) counts.c4xx_other.add(1);
  else counts.no_response.add(1);
}

// COPIES identical requests for one key, sent in one batch. Checks what the brief asks of idempotency:
// every success returns the same body, and (in the database, afterwards) exactly one payment exists.
function duplicates(phase, i) {
  const merchant = merchants[Math.floor(rand(i, 4) * merchants.length)];
  const headers = AUTH === 'jwt' ? { Authorization: `Bearer ${merchant.jwt}` } : { 'X-API-Key': merchant.apiKey };
  const request = ['POST', `${BASE}/api/v1/payments`, JSON.stringify({ amount: 1000, currency: 'USD' }), {
    headers: { ...headers, 'Content-Type': 'application/json', 'Idempotency-Key': `${__ENV.RUN_ID}-${phase}-${i}` },
    timeout: '20s',
  }];
  const responses = http.batch(Array.from({ length: COPIES }, () => request));
  if (phase !== 'measure') return;
  const successes = new Set();
  for (const res of responses) {
    record(res, false);
    if (res.status === 201) successes.add(String(res.body));
  }
  counts.keys.add(1);
  if (successes.size === 0) counts.keys_no_success.add(1);
  else counts.keys_ok.add(1);
  if (successes.size > 1) counts.keys_bodies_differ.add(1);
}

export function handleSummary(data) {
  return { [__ENV.OUT]: JSON.stringify(data.metrics, null, 1) };
}
