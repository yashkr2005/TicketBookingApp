#!/usr/bin/env node
/**
 * Tatkal Booking - THUNDERING-HERD flood test (blueprint Days 7 / 14 / 21)
 *
 * Fires a burst of concurrent booking requests with MULTIPLE user identities
 * (the rate limiter is per-user: N users => N*5 req/s aggregate) and then
 * verifies SYSTEM CORRECTNESS, not just throughput:
 *
 *   - TATKAL: most requests answer 202 quickly (fast path); sold-out ones 400;
 *     every accepted PNR is polled until it leaves PENDING (slow-path drain).
 *     VERDICT: total CONFIRMED seats must never exceed the quota capacity.
 *   - GENERAL: sync path under contention; 200 = confirmed, 409 = lost the
 *     optimistic-lock race, 400 = sold out. VERDICT: confirmed <= capacity.
 *
 * Usage:
 *   node loadtest/flood-test.mjs --url http://localhost:8080 \
 *        --train 1 --date 2027-06-15 --coach SL --quota TATKAL \
 *        --users 20 --concurrency 100 --total 2000 --drain-timeout 120
 *
 * Tip: --date far in the future keeps the flood off demo partitions.
 * No external dependencies - uses Node 20+ global fetch.
 */

const args = process.argv.slice(2);
const getArg = (name, fallback) => {
  const i = args.indexOf(`--${name}`);
  return i !== -1 && args[i + 1] !== undefined ? args[i + 1] : fallback;
};

const BASE_URL = getArg('url', 'http://localhost:8080');
const TRAIN_ID = Number(getArg('train', '1'));
const TRAVEL_DATE = getArg('date', new Date(Date.now() + 86_400_000).toISOString().slice(0, 10));
const COACH = getArg('coach', 'SL');
const QUOTA = getArg('quota', 'TATKAL');
const USERS = Number(getArg('users', '20'));
const CONCURRENCY = Number(getArg('concurrency', '100'));
const TOTAL = Number(getArg('total', '2000'));
const DRAIN_TIMEOUT_S = Number(getArg('drain-timeout', '120'));
// Per-user client-side pacing (reqs/sec/user); 4 stays under the 5 rps server bucket.
const PACER_RPS = Number(getArg('pacer-rps', '4'));

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const stamp = () => Date.now();

// ---- 1. Provision N distinct load users (unique emails = unique rate buckets) ----
async function provisionUsers() {
  const tokens = [];
  for (let i = 0; i < USERS; i++) {
    const email = `flood-${stamp()}-${i}@tatkal.load`;
    const res = await fetch(`${BASE_URL}/api/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: `Flood ${i}`, email, password: 'Load123!__' }),
    });
    if (!res.ok) throw new Error(`register user ${i} failed: HTTP ${res.status}`);
    const data = await res.json();
    tokens.push({ token: data.token, nextAllowed: 0, pnrs: [] });
    process.stdout.write(`\rprovisioned ${i + 1}/${USERS} users`);
  }
  console.log('');
  return tokens;
}

// ---- 2. Capacity readout BEFORE firing (the oversell denominator) ----
async function readCapacity(token) {
  const res = await fetch(`${BASE_URL}/api/trains/${TRAIN_ID}/availability?date=${TRAVEL_DATE}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!res.ok) throw new Error(`availability lookup failed: HTTP ${res.status}`);
  const rows = await res.json();
  const row = rows.find((r) => r.coachClass === COACH && r.quotaType === QUOTA);
  if (!row) throw new Error(`no ${COACH}/${QUOTA} partition for train ${TRAIN_ID} on ${TRAVEL_DATE}`);
  return row.seatsAvailable;
}

const stats = { latencies: [], statuses: {}, accepted: [] }; // accepted: {pnr, tokenIdx}

async function fireOne(tokens, n) {
  const owner = tokens[n % tokens.length];
  // Client-side pacing: never exceed PACER_RPS per identity so 429s mean edge, not our burst.
  const wait = owner.nextAllowed - Date.now();
  if (wait > 0) await sleep(wait);
  owner.nextAllowed = Date.now() + 1000 / PACER_RPS;

  const started = performance.now();
  try {
    const res = await fetch(`${BASE_URL}/api/bookings`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${owner.token}` },
      body: JSON.stringify({ trainId: TRAIN_ID, travelDate: TRAVEL_DATE, coachClass: COACH, quotaType: QUOTA, seats: 1 }),
    });
    stats.latencies.push(performance.now() - started);
    stats.statuses[res.status] = (stats.statuses[res.status] || 0) + 1;
    if (res.status === 202) {
      const data = await res.json().catch(() => ({}));
      if (data.pnr) stats.accepted.push({ pnr: data.pnr, tokenIdx: n % tokens.length });
    } else {
      await res.arrayBuffer().catch(() => {});
    }
  } catch {
    stats.statuses.NETWORK_ERR = (stats.statuses.NETWORK_ERR || 0) + 1;
  }
}
// ---- 3. Drain: poll every accepted PNR until it leaves PENDING (slow path) ----
async function pollOnce(entry, tokens) {
  const res = await fetch(`${BASE_URL}/api/bookings/${entry.pnr}`, {
    headers: { Authorization: `Bearer ${tokens[entry.tokenIdx].token}` },
  });
  if (!res.ok) return 'ERROR';
  return (await res.json()).status;
}

async function drain(tokens) {
  const pending = new Map(stats.accepted.map((a) => [a.pnr, a]));
  const finalCounts = {};
  const deadline = Date.now() + DRAIN_TIMEOUT_S * 1000;
  while (pending.size > 0 && Date.now() < deadline) {
    await sleep(2000);
    for (const [pnr, entry] of [...pending]) {
      try {
        const status = await pollOnce(entry, tokens);
        if (status && status !== 'PENDING') {
          pending.delete(pnr);
          finalCounts[status] = (finalCounts[status] || 0) + 1;
        }
      } catch { /* transient: retry next round */ }
    }
    process.stdout.write(`\rdraining… resolved=${stats.accepted.length - pending.size}/${stats.accepted.length}`);
  }
  console.log('');
  return { finalCounts, unresolved: pending.size };
}

async function main() {
  console.log(`FLOOD: ${TOTAL} reqs, concurrency=${CONCURRENCY}, users=${USERS} -> train ${TRAIN_ID} ${TRAVEL_DATE} ${COACH}/${QUOTA}`);
  const tokens = await provisionUsers();
  const capacity = await readCapacity(tokens[0].token);
  console.log(`quota capacity before firing: ${capacity} seat(s)`);

  const wallStart = performance.now();
  let inFlight = 0;
  let issued = 0;
  await new Promise((resolve) => {
    const pump = () => {
      while (inFlight < CONCURRENCY && issued < TOTAL) {
        issued += 1;
        inFlight += 1;
        fireOne(tokens, issued).finally(() => {
          inFlight -= 1;
          if (issued === TOTAL && inFlight === 0) resolve();
          else pump();
        });
      }
    };
    pump();
  });
  const wallMs = performance.now() - wallStart;
  const sorted = [...stats.latencies].sort((a, b) => a - b);
  const pct = (p) => (sorted.length ? sorted[Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length))] : 0);

  let drainRes = { finalCounts: {}, unresolved: 0 };
  if (QUOTA === 'TATKAL' && stats.accepted.length > 0) {
    console.log(`draining ${stats.accepted.length} accepted PNRs (timeout ${DRAIN_TIMEOUT_S}s)…`);
    drainRes = await drain(tokens);
  }

  const st = (c) => stats.statuses[c] || 0;
  const confirmed = QUOTA === 'TATKAL'
    ? (drainRes.finalCounts.CONFIRMED || 0)           // 1 seat per request
    : st(200);                                         // sync path confirms inline
  const failed = (drainRes.finalCounts.FAILED || 0);

  console.log('\n========== FLOOD RESULTS ==========');
  console.log(`Wall time:        ${(wallMs / 1000).toFixed(2)}s`);
  console.log(`Throughput:       ${(TOTAL / (wallMs / 1000)).toFixed(0)} req/s`);
  console.log(`Latency p50/p90/p99: ${pct(50).toFixed(1)} / ${pct(90).toFixed(1)} / ${pct(99).toFixed(1)} ms`);
  console.log('Status distribution:');
  for (const [code, count] of Object.entries(stats.statuses).sort()) {
    console.log(`  ${code}: ${count}`);
  }
  if (QUOTA === 'TATKAL') {
    console.log('Drain outcome:', JSON.stringify(drainRes.finalCounts), `unresolved=${drainRes.unresolved}`);
  }

  // ---- 4. VERDICT: correctness under flood ----
  const problems = [];
  if (confirmed > capacity) problems.push(`OVERSELL: ${confirmed} confirmed > ${capacity} capacity`);
  if (drainRes.unresolved > 0) problems.push(`${drainRes.unresolved} PNRs stuck in PENDING after drain`);
  if (st(429) > 0) problems.push(`${st(429)} requests rate-limited (raise --users or lower --pacer-rps)`);
  if (st('NETWORK_ERR') > 0) problems.push('network errors observed');

  console.log('===================================');
  if (problems.length === 0) {
    console.log(`✅ PASS: ${confirmed}/${capacity} seats confirmed, no oversell, no stuck PNRs.`);
  } else {
    console.log('❌ FAIL:');
    problems.forEach((p) => console.log(`  - ${p}`));
    process.exitCode = 1;
  }
}

main();
