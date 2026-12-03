#!/usr/bin/env node
/**
 * Tatkal automated test framework.
 * Runs security, penetration, rate-limit, load and flood scenarios against a
 * running backend and prints a pass/fail report.
 *
 * Usage:
 *   node loadtest/test-framework.mjs --url http://localhost:8080
 */
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));

const args = process.argv.slice(2);
const getArg = (n, fb) => { const i = args.indexOf(`--${n}`); return i !== -1 && args[i + 1] !== undefined ? args[i + 1] : fb; };
const BASE_URL = getArg('url', 'http://localhost:8080').replace(/\/$/, '');
const REPORT = getArg('report', resolve(__dirname, 'test-report.json'));

const results = [];
function record(id, pass, details = '') {
  results.push({ id, pass: !!pass, details: String(details) });
  console.log(`${pass ? '✅' : '❌'} ${id}${details ? ' - ' + details : ''}`);
}

async function http(path, opts = {}) {
  try {
    const res = await fetch(BASE_URL + path, opts);
    const text = await res.text();
    let json = null;
    try { json = JSON.parse(text); } catch {}
    const cookies = typeof res.headers.getSetCookie === 'function'
      ? res.headers.getSetCookie()
      : (res.headers.get('set-cookie') ? [res.headers.get('set-cookie')] : []);
    return { res, status: res.status, text, json, cookies, error: null };
  } catch (e) {
    return { res: null, status: 0, text: '', json: null, cookies: [], error: e.message || String(e) };
  }
}

function cookieHeader(cookies) {
  return cookies.map(c => c.split(';')[0]).join('; ');
}

async function registerUser(tag) {
  const email = `auto-${tag}-${Date.now()}@tatkal.test`;
  const r = await http('/api/auth/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name: `Auto ${tag}`, email, password: 'AutoPass123!' }),
  });
  const cookies = r.cookies;
  const token = r.json?.token;
  return { email, token, cookies, cookieHeader: cookieHeader(cookies) };
}

function runNode(script, extraArgs = []) {
  return new Promise((resolve) => {
    const child = spawn(process.execPath, [script, ...extraArgs], { stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '', err = '';
    child.stdout.on('data', d => { out += d; process.stdout.write(d); });
    child.stderr.on('data', d => { err += d; process.stderr.write(d); });
    child.on('close', code => resolve({ code, out, err }));
  });
}

async function main() {
  const health = await http('/actuator/health');
  if (health.status !== 200) {
    console.error(`\nBackend not reachable at ${BASE_URL} (status=${health.status}, error=${health.error || 'n/a'}).`);
    console.error('Start the backend with the dev profile (and Postgres/Redis/Kafka) first, then re-run.');
    process.exit(1);
  }
  console.log('Backend health: OK\n');

  console.log(`\n=== Tatkal automated test framework against ${BASE_URL} ===\n`);

  // TC-100 unauthenticated
  {
    const r = await http('/api/users/me');
    record('TC-100', r.status === 401, `status=${r.status}`);
  }

  // TC-101 RBAC non-admin
  {
    const u = await registerUser('rbac');
    const r = await http('/api/admin/ping', { headers: { Authorization: `Bearer ${u.token}` } });
    record('TC-101', r.status === 403, `status=${r.status}`);
  }

  // TC-107 CSRF missing header (cookie auth)
  {
    const u = await registerUser('csrf');
    const r = await http('/api/bookings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Cookie: u.cookieHeader },
      body: JSON.stringify({ trainId: 1, travelDate: '2027-06-15', coachClass: 'SL', quotaType: 'TATKAL', seats: 1 }),
    });
    record('TC-107', r.status === 403, `status=${r.status}`);
  }

  // TC-108 CSRF with header
  {
    const u = await registerUser('csrfok');
    const xsrf = u.cookies.find(c => c.startsWith('XSRF-TOKEN='));
    const xsrfVal = xsrf ? decodeURIComponent(xsrf.split('=')[1].split(';')[0]) : '';
    const r = await http('/api/bookings', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Cookie: u.cookieHeader,
        'X-XSRF-TOKEN': xsrfVal,
      },
      body: JSON.stringify({ trainId: 1, travelDate: '2027-06-15', coachClass: 'SL', quotaType: 'TATKAL', seats: 1 }),
    });
    record('TC-108', r.status !== 403, `status=${r.status}`);
  }

  // TC-400 cache penetration
  {
    let all404 = true;
    for (let i = 0; i < 25; i++) {
      const r = await http('/api/trains/999999');
      if (r.status !== 404) { all404 = false; break; }
      await new Promise(res => setTimeout(res, 250));
    }
    record('TC-400', all404, '25x /api/trains/999999');
  }

  // TC-700 rate limiting
  {
    const u = await registerUser('ratelimit');
    let saw429 = false;
    await Promise.all(Array.from({ length: 30 }, async () => {
      const r = await http('/api/bookings', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${u.token}` },
        body: JSON.stringify({ trainId: 1, travelDate: '2027-06-15', coachClass: 'SL', quotaType: 'TATKAL', seats: 1 }),
      });
      if (r.status === 429) saw429 = true;
    }));
    record('TC-700', saw429, '30 concurrent single-user requests');
  }

  // TC-200 load test (subprocess)
  {
    const u = await registerUser('load');
    const res = await runNode(resolve(__dirname, 'load-test.mjs'), [
      '--url', BASE_URL, '--token', u.token, '--train', '1', '--quota', 'TATKAL',
      '--concurrency', '50', '--total', '500',
    ]);
    record('TC-200', res.code === 0, `exit=${res.code}`);
  }

  // TC-300 flood test (subprocess)
  {
    const res = await runNode(resolve(__dirname, 'flood-test.mjs'), [
      '--url', BASE_URL, '--train', '1', '--date', '2027-09-01', '--coach', 'SL',
      '--quota', 'TATKAL', '--users', '50', '--concurrency', '25', '--total', '200',
    ]);
    record('TC-300', res.code === 0, `exit=${res.code}`);
  }

  const passed = results.filter(r => r.pass).length;
  const failed = results.length - passed;
  const report = { baseUrl: BASE_URL, timestamp: new Date().toISOString(), passed, failed, results };
  writeFileSync(REPORT, JSON.stringify(report, null, 2));
  console.log(`\n=== SUMMARY: ${passed}/${results.length} passed, ${failed} failed ===`);
  console.log(`Report: ${REPORT}`);
  process.exitCode = failed > 0 ? 1 : 0;
}

main().catch(e => { console.error(e); process.exitCode = 1; });
