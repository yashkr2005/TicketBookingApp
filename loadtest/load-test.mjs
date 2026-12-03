#!/usr/bin/env node
/**
 * Tatkal Booking - Load Test (blueprint Days 7 / 14 / 21)
 *
 * Simulates N concurrent booking requests and reports latency percentiles +
 * status-code distribution. Use it to validate each phase:
 *
 *   Phase 1 (Day 7):  --quota GENERAL  (sync path, watch Postgres)
 *   Phase 2 (Day 14): --quota GENERAL  (Redis shields DB from reads)
 *   Phase 3 (Day 21): --quota TATKAL   (API answers 202 while Kafka buffers)
 *
 * Usage:
 *   node loadtest/load-test.mjs --url http://localhost:8080 --token <JWT> \
 *        --train 1 --quota TATKAL --concurrency 500 --total 10000
 *
 * No external dependencies - uses Node 20+ global fetch.
 */

const args = process.argv.slice(2);
const getArg = (name, fallback) => {
  const i = args.indexOf(`--${name}`);
  return i !== -1 && args[i + 1] ? args[i + 1] : fallback;
};

const BASE_URL = getArg('url', 'http://localhost:8080');
const TOKEN = getArg('token', '');
const TRAIN_ID = Number(getArg('train', '1'));
const TRAVEL_DATE = getArg('date', new Date(Date.now() + 86_400_000).toISOString().slice(0, 10));
const COACH = getArg('coach', 'SL');
const QUOTA = getArg('quota', 'TATKAL');
const CONCURRENCY = Number(getArg('concurrency', '200'));
const TOTAL = Number(getArg('total', '2000'));

if (!TOKEN) {
  console.error('Missing --token. Login via POST /api/auth/login and pass the JWT.');
  process.exit(1);
}

const results = { latencies: [], statuses: {} };

async function fireOne(i) {
  const started = performance.now();
  try {
    const res = await fetch(`${BASE_URL}/api/bookings`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${TOKEN}`,
      },
      body: JSON.stringify({
        trainId: TRAIN_ID,
        travelDate: TRAVEL_DATE,
        coachClass: COACH,
        quotaType: QUOTA,
        seats: 1,
      }),
    });
    results.latencies.push(performance.now() - started);
    results.statuses[res.status] = (results.statuses[res.status] || 0) + 1;
    await res.arrayBuffer(); // drain
  } catch {
    results.statuses['NETWORK_ERR'] = (results.statuses['NETWORK_ERR'] || 0) + 1;
  }
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length));
  return sorted[idx];
}

async function main() {
  console.log(`Firing ${TOTAL} requests (concurrency=${CONCURRENCY}) -> ${QUOTA} quota, train ${TRAIN_ID}, ${TRAVEL_DATE}`);
  const wallStart = performance.now();

  let inFlight = 0;
  let issued = 0;
  await new Promise((resolve) => {
    const pump = () => {
      while (inFlight < CONCURRENCY && issued < TOTAL) {
        issued += 1;
        inFlight += 1;
        fireOne(issued).finally(() => {
          inFlight -= 1;
          if (issued === TOTAL && inFlight === 0) resolve();
          else pump();
        });
      }
    };
    pump();
  });

  const wallMs = performance.now() - wallStart;
  const sorted = [...results.latencies].sort((a, b) => a - b);

  console.log('\n========== LOAD TEST RESULTS ==========');
  console.log(`Total requests:   ${TOTAL}`);
  console.log(`Wall time:        ${(wallMs / 1000).toFixed(2)}s`);
  console.log(`Throughput:       ${(TOTAL / (wallMs / 1000)).toFixed(0)} req/s`);
  console.log(`Latency p50:      ${percentile(sorted, 50).toFixed(1)} ms`);
  console.log(`Latency p90:      ${percentile(sorted, 90).toFixed(1)} ms`);
  console.log(`Latency p99:      ${percentile(sorted, 99).toFixed(1)} ms`);
  console.log(`Latency max:      ${(sorted[sorted.length - 1] || 0).toFixed(1)} ms`);
  console.log('\nStatus distribution:');
  for (const [status, count] of Object.entries(results.statuses).sort()) {
    console.log(`  ${status}: ${count} (${((count / TOTAL) * 100).toFixed(1)}%)`);
  }
  console.log('=======================================');
  console.log(`Expectation (TATKAL): most responses are 202 within ms while the worker drains Kafka.`);
  console.log(`Expectation (GENERAL): 200/409 distribution reflecting optimistic-lock contention.`);
}

main();