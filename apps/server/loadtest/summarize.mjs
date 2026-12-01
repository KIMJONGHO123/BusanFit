// TASK-025 측정 결과(k6 --summary-export + 스텁 통계)를 Markdown 표로 요약한다.
// 사용: node loadtest/summarize.mjs <결과 폴더>
import { readdirSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const dir = process.argv[2];
const sec = ms => (ms == null ? '-' : (ms / 1000).toFixed(2));
const rows = readdirSync(dir).filter(f => f.endsWith('.json') && !f.endsWith('.stub.json')).map(f => {
  const label = f.replace(/\.json$/, '');
  const [, profile, s, u] = label.match(/-(real|slow|timeout)-s(\d+)-u(\d+)$/) ?? [];
  const m = JSON.parse(readFileSync(join(dir, f), 'utf8')).metrics;
  const d = m['http_req_duration{name:diagnose}'] ?? {};
  const ok = m['checks{name:diagnose}'] ?? {};
  const stubFile = join(dir, `${label}.stub.json`);
  const stub = existsSync(stubFile) ? JSON.parse(readFileSync(stubFile, 'utf8')) : {};
  const calls = (stub.tour ?? 0) + (stub.tmap ?? 0);
  // 200 응답 1건은 장소 수 × 2(TourAPI + TMAP)번 외부 호출을 시도한다. 스텁에 도달하지 못한 호출은 서버에서 미확인으로 바뀐다.
  const expected = (ok.passes ?? 0) * +s * 2;
  return { profile, stops: +s, users: +u, count: d.count, p50: d.med, p95: d['p(95)'], max: d.max,
    success: ok.value != null ? `${(ok.value * 100).toFixed(1)}%` : '-', calls, maxInFlight: stub.maxInFlight,
    reach: expected ? `${Math.min(100, calls / expected * 100).toFixed(1)}%` : '-' };
});
const order = { real: 0, slow: 1, timeout: 2 };
rows.sort((a, b) => order[a.profile] - order[b.profile] || a.stops - b.stops || a.users - b.users);
console.log('| 지연 프로필 | 장소 수 | 동시 사용자 | 진단 수 | p50(s) | p95(s) | 최대(s) | 200 비율 | 외부 호출 도달률 | 최대 동시 외부 호출 |');
console.log('|---|---|---|---|---|---|---|---|---|---|');
for (const r of rows) {
  console.log(`| ${r.profile} | ${r.stops} | ${r.users} | ${r.count ?? '-'} | ${sec(r.p50)} | ${sec(r.p95)} | ${sec(r.max)} | ${r.success} | ${r.reach} | ${r.maxInFlight ?? '-'} |`);
}
