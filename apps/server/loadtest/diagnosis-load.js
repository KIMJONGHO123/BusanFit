// TASK-025 진단 API 부하 측정(k6).
// env: BASE_URL, STOPS(장소 수), USERS(동시 사용자), DURATION, PLACE_IDS(쉼표 구분 TourAPI contentId), LABEL
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://127.0.0.1:18080';
const STOPS = Number(__ENV.STOPS || 3);
const USERS = Number(__ENV.USERS || 1);
const IDS = (__ENV.PLACE_IDS || '').split(',').filter(Boolean);

const decisions = new Counter('diagnosis_decision');

export const options = {
  scenarios: { diagnose: { executor: 'constant-vus', vus: USERS, duration: __ENV.DURATION || '60s', gracefulStop: '130s' } },
  summaryTrendStats: ['min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max', 'count'],
  // setup의 가입·로그인 요청을 제외한 진단 요청만 집계하기 위한 하위 지표.
  thresholds: { 'http_req_duration{name:diagnose}': ['max>=0'], 'checks{name:diagnose}': ['rate>=0'] },
};

export function setup() {
  // 로컬 측정 전용 계정(실행마다 새로 생성). 운영 계정·실제 사용자 정보와 무관하다.
  const email = `loadtest-${Date.now()}@busanfit.test`;
  const password = `lt-${Date.now()}-pw`;
  const json = { headers: { 'Content-Type': 'application/json' } };
  http.post(`${BASE}/api/user/signup`, JSON.stringify({ email, password, nickname: 'loadtest' }), json);
  const login = http.post(`${BASE}/api/user/login`, JSON.stringify({ email, password }), json);
  const token = login.json('accessToken');
  if (!token) throw new Error(`login failed: ${login.status}`);
  return { token };
}

export default function (data) {
  if (IDS.length < STOPS) throw new Error('PLACE_IDS가 STOPS보다 적습니다.');
  const offset = (__VU + __ITER) % IDS.length;
  const stops = Array.from({ length: STOPS }, (_, i) => ({
    placeId: `tourapi-${IDS[(offset + i) % IDS.length]}`,
    plannedStaySeconds: 1800,
    activities: [],
  }));
  const body = {
    travelDate: '2026-12-15', startTime: '09:00', endTime: '21:00', timeZone: 'Asia/Seoul', transportMode: 'CAR',
    departure: { name: '부산역', latitude: 35.115225, longitude: 129.042243 },
    stops,
  };
  const res = http.post(`${BASE}/api/v2/planner/diagnose`, JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${data.token}` },
    timeout: '120s',
    tags: { name: 'diagnose' },
  });
  check(res, { 'status 200': r => r.status === 200 }, { name: 'diagnose' });
  if (res.status === 200) {
    const r = res.json();
    decisions.add(1, { decision: r.decision, verification: r.verificationStatus });
  }
}
