// TASK-025 부하 측정용 TourAPI·TMAP 스텁. 의존성 없음(Node 내장 http).
// 응답 구조는 서버 Adapter가 파싱하는 필드만 합성하며 외부 원본 응답을 저장·재생하지 않는다.
//
// 실행: node loadtest/external-stub.mjs [port] [profile]
// 지연 프로필(런타임 변경: GET /__profile?name=...):
//   real     실측 표본(loadtest/real-latency-samples.json)에서 무작위 복원 추출
//   slow     2000ms ± 10%
//   timeout  10% 요청은 6000ms(서버 타임아웃 5s 초과), 나머지는 real
// 통계: GET /__stats (호출 수·최대 동시 처리 수), GET /__reset
import http from 'node:http';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const port = Number(process.argv[2] ?? 18090);
let profile = process.argv[3] ?? 'real';
const samples = JSON.parse(readFileSync(join(here, 'real-latency-samples.json'), 'utf8'));

const pick = list => list[Math.floor(Math.random() * list.length)];
function delayFor(kind) {
  if (profile === 'slow') return 2000 * (0.9 + Math.random() * 0.2);
  if (profile === 'timeout' && Math.random() < 0.1) return 6000;
  return pick(samples[kind]);
}

const stats = { tour: 0, tmap: 0, inFlight: 0, maxInFlight: 0 };

// 부산 범위 안에서 contentId로 결정되는 좌표(같은 ID → 같은 좌표).
function coordinateOf(id) {
  let h = 2166136261;
  for (const c of id) h = Math.imul(h ^ c.charCodeAt(0), 16777619) >>> 0;
  return { lat: 35.05 + (h % 1000) / 1000 * 0.2, lon: 128.95 + ((h >>> 10) % 1000) / 1000 * 0.25 };
}

function tourResponse(url) {
  const id = url.searchParams.get('contentId') ?? '';
  const c = coordinateOf(id);
  return { response: { header: { resultCode: '0000', resultMsg: 'OK' }, body: { totalCount: 1, items: { item: [
    { contentid: id, title: `스텁 장소 ${id}`, mapx: String(c.lon), mapy: String(c.lat), lDongRegnCd: '26', addr1: '부산광역시 스텁구 스텁로 1' },
  ] } } } };
}

function tmapResponse(body) {
  const { startX, startY, endX, endY } = JSON.parse(body);
  const meters = Math.round(Math.hypot((endX - startX) * 91000, (endY - startY) * 111000) * 1.3);
  return { type: 'FeatureCollection', features: [
    { type: 'Feature', geometry: { type: 'Point', coordinates: [startX, startY] },
      properties: { totalTime: Math.max(60, Math.round(meters / 8.3)), totalDistance: meters } },
    { type: 'Feature', geometry: { type: 'LineString', coordinates: [[startX, startY], [endX, endY]] }, properties: {} },
  ] };
}

http.createServer((req, res) => {
  const url = new URL(req.url, 'http://stub');
  if (url.pathname === '/__profile') {
    profile = url.searchParams.get('name') ?? profile;
    return res.end(JSON.stringify({ profile }));
  }
  if (url.pathname === '/__stats') return res.end(JSON.stringify({ profile, ...stats }));
  if (url.pathname === '/__reset') {
    Object.assign(stats, { tour: 0, tmap: 0, maxInFlight: stats.inFlight });
    return res.end('{}');
  }
  const kind = url.pathname.startsWith('/tour/') ? 'tour' : url.pathname.startsWith('/tmap/') ? 'tmap' : null;
  if (!kind) { res.statusCode = 404; return res.end(); }
  let body = '';
  req.on('data', chunk => { body += chunk; });
  req.on('end', () => {
    stats[kind]++;
    stats.inFlight++;
    stats.maxInFlight = Math.max(stats.maxInFlight, stats.inFlight);
    setTimeout(() => {
      stats.inFlight--;
      if (res.destroyed) return;
      res.setHeader('Content-Type', 'application/json');
      res.end(JSON.stringify(kind === 'tour' ? tourResponse(url) : tmapResponse(body)));
    }, delayFor(kind));
  });
  res.on('close', () => { /* 클라이언트 타임아웃으로 끊겨도 inFlight는 타이머에서 감소 */ });
}).listen(port, '127.0.0.1', () => console.log(`external stub on 127.0.0.1:${port} profile=${profile}`));
